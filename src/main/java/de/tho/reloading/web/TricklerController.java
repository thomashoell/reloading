package de.tho.reloading.web;

import de.tho.reloading.config.TricklerProperties;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Trickler;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.TricklerRepository;
import de.tho.reloading.service.TrashService;
import de.tho.reloading.service.TricklerClient;
import de.tho.reloading.user.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.RoundingMode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The powder tricklers of the user (see {@link TricklerClient}): add one by its address, choose which of its
 * profiles to use, watch what it weighs, and send it the charge of a load as target.
 * <p>
 * A trickler is the user's own device. Unlike the other data nobody else sees it, not even an administrator:
 * every access goes through the owner. The application sets it up and can stop it; it never starts it.
 */
@Controller
public class TricklerController {

    private static final String PATH = "/tricklers";

    private final TricklerRepository repository;
    private final LoadRepository loads;
    private final TricklerClient client;
    private final TricklerProperties properties;
    private final CurrentUser currentUser;
    private final TrashService trash;

    public TricklerController(TricklerRepository repository, LoadRepository loads, TricklerClient client,
                              TricklerProperties properties, CurrentUser currentUser, TrashService trash) {
        this.repository = repository;
        this.loads = loads;
        this.client = client;
        this.properties = properties;
        this.currentUser = currentUser;
        this.trash = trash;
    }

    @GetMapping(PATH)
    public String list(Model model) {
        List<Trickler> tricklers = own(currentUser.get());
        model.addAttribute("tricklers", tricklers);
        model.addAttribute("enabled", properties.enabled());
        return "tricklers/list";
    }

    @GetMapping(PATH + "/new")
    public String create(Model model) {
        TricklerForm form = new TricklerForm();
        form.setAddress("http://");
        return form(form, null, model);
    }

    @GetMapping(PATH + "/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        Trickler trickler = find(id);
        TricklerForm form = new TricklerForm();
        form.setName(trickler.getName());
        form.setAddress(trickler.getAddress());
        form.setProfile(trickler.getProfile());
        return form(form, trickler, model);
    }

    @PostMapping(PATH)
    public String saveNew(@Valid @ModelAttribute("form") TricklerForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return save(new Trickler(), null, form, result, model, redirect);
    }

    @PostMapping(PATH + "/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") TricklerForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        Trickler trickler = find(id);
        return save(trickler, trickler, form, result, model, redirect);
    }

    @PostMapping(PATH + "/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        Trickler trickler = find(id);
        try {
            trash.discard(new TrashService.Ref(TrashService.Kind.TRICKLER, trickler.getId()), trickler.getOwner());
            redirect.addFlashAttribute("success", "\"" + trickler.getName() + "\" liegt jetzt im Papierkorb.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error", "\"" + trickler.getName() + "\" kann nicht gelöscht werden.");
        }
        return "redirect:" + PATH;
    }

    /**
     * What the trickler says right now, for the page to show while it is open (static/js/trickler.js): weight,
     * whether it runs, target and profile; or that it can't be reached.
     */
    @GetMapping(PATH + "/{id}/state")
    @ResponseBody
    public Map<String, Object> state(@PathVariable UUID id) {
        Trickler trickler = find(id);
        Map<String, Object> state = new LinkedHashMap<>();
        try {
            TricklerClient.State now = client.state(trickler);
            state.put("reachable", true);
            state.put("weight", now.weight() == null ? null : now.weight().setScale(3, RoundingMode.HALF_UP).toPlainString());
            state.put("running", now.running());
            state.put("target", client.target(trickler).setScale(3, RoundingMode.HALF_UP).toPlainString());
            state.put("profile", client.profile(trickler));
            // empty if the scale is set to something the application can't send a charge in
            state.put("unit", now.weightUnit() == null ? "" : now.weightUnit().getSymbol());
            state.put("unitKnown", now.weightUnit() != null);
        } catch (TricklerClient.Unreachable e) {
            state.clear();
            state.put("reachable", false);
            state.put("message", e.getMessage());
        }
        return state;
    }

    @PostMapping(PATH + "/{id}/stop")
    public String stop(@PathVariable UUID id, RedirectAttributes redirect) {
        Trickler trickler = find(id);
        try {
            if (client.stop(trickler)) {
                redirect.addFlashAttribute("success", "\"" + trickler.getName() + "\" ist gestoppt.");
            } else {
                redirect.addFlashAttribute("error", "\"" + trickler.getName() + "\" läuft noch. Bitte am Gerät stoppen.");
            }
        } catch (TricklerClient.Unreachable e) {
            redirect.addFlashAttribute("error", e.getMessage() + " Bitte am Gerät stoppen.");
        }
        return "redirect:" + PATH + "/" + id + "/edit";
    }

    /**
     * Sets a trickler of the user up for a load, also a step of a ladder: its profile, and the powder charge as
     * target. The trickler is started at the device.
     *
     * @param trickler which one; may be left out if the user has only one
     * @param ladder   the ladder to return to, for a step sent from its page; otherwise back to the load
     */
    @PostMapping("/loads/{load}/trickler")
    public String send(@PathVariable UUID load, @RequestParam(required = false) UUID trickler,
                       @RequestParam(required = false) UUID ladder, RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        Load recipe = loads.findByIdAndOwner(load, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        // built from ids of the database, never from the request
        String back = recipe.getLadder() != null && recipe.getLadder().equals(ladder)
                ? "redirect:/ladders/" + recipe.getLadder() + "/edit" : "redirect:/loads/" + recipe.getId() + "/edit";
        List<Trickler> own = own(user);
        Trickler device = trickler != null
                ? own.stream().filter(candidate -> candidate.getId().equals(trickler)).findFirst().orElse(null)
                : own.size() == 1 ? own.getFirst() : null;
        if (device == null) {
            redirect.addFlashAttribute("error", "Bitte einen Trickler wählen.");
            return back;
        }
        try {
            TricklerClient.Target target = client.setUp(device, device.getProfile(), recipe.getPowderCharge());
            redirect.addFlashAttribute("success", "\"" + device.getName() + "\" ist eingestellt: Ziel " + target.text()
                    + (device.getProfile() == null ? "" : ", Profil " + device.getProfile())
                    + ". Gestartet wird am Gerät.");
        } catch (TricklerClient.Refused | TricklerClient.Unreachable e) {
            redirect.addFlashAttribute("error", "\"" + device.getName() + "\": " + e.getMessage());
        }
        return back;
    }

    /** @param stored null for a new trickler */
    private String save(Trickler trickler, Trickler stored, TricklerForm form, BindingResult result, Model model,
                        RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        if (!result.hasFieldErrors("address")) {
            String refusal = properties.refusal(form.getAddress());
            if (refusal != null) {
                result.rejectValue("address", "refused", refusal);
            }
        }
        if (!result.hasErrors()) {
            // the owner comes from the login, never from the request
            trickler.setOwner(user.getId());
            trickler.setName(form.getName().strip());
            trickler.setAddress(TricklerProperties.normalize(form.getAddress()));
            trickler.setProfile(form.getProfile() == null || form.getProfile().isBlank() ? null : form.getProfile().strip());
            try {
                Trickler saved = repository.save(trickler);
                redirect.addFlashAttribute("success", "\"" + saved.getName() + "\" wurde gespeichert.");
                return "redirect:" + PATH + "/" + saved.getId() + "/edit";
            } catch (DuplicateKeyException e) {
                result.rejectValue("name", "duplicate", "Einen Trickler mit dieser Bezeichnung hast du bereits.");
            }
        }
        return form(form, stored, model);
    }

    /** @param stored null for a new trickler */
    private String form(TricklerForm form, Trickler stored, Model model) {
        UUID id = stored == null ? null : stored.getId();
        model.addAttribute("form", form);
        model.addAttribute("enabled", properties.enabled());
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        model.addAttribute("stateUrl", id == null ? null : PATH + "/" + id + "/state");
        model.addAttribute("stopAction", id == null ? null : PATH + "/" + id + "/stop");
        // the profiles are kept on the device: offered as far as it answers; the one chosen stays whatever it says
        List<String> profiles = new java.util.ArrayList<>();
        String unreachable = null;
        if (stored != null) {
            try {
                profiles.addAll(client.profiles(stored));
            } catch (TricklerClient.Unreachable e) {
                unreachable = e.getMessage();
            }
        }
        if (form.getProfile() != null && !form.getProfile().isBlank() && !profiles.contains(form.getProfile())) {
            profiles.add(form.getProfile());
        }
        model.addAttribute("profiles", profiles);
        model.addAttribute("unreachable", unreachable);
        return "tricklers/form";
    }

    private List<Trickler> own(AppUser user) {
        return repository.findByOwner(user.getId()).stream()
                .sorted(Comparator.comparing(Trickler::getName, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** The trickler of the current user with this id; 404 for anybody else's. */
    private Trickler find(UUID id) {
        return repository.findByIdAndOwner(id, currentUser.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
