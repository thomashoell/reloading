package de.tho.reloading.web;

import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.ShortCode;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Optional;
import java.util.UUID;

/**
 * Opens what a printed slip belongs to: the user types the short code of the slip into the field in the page
 * header. A code is only looked up among the rows of the user who is logged in, so the code of somebody else
 * leads nowhere, exactly like a code that does not exist.
 */
@Controller
public class CodeController {

    private final ProcessedCaseRepository processedCaseRepository;
    private final CartridgeBatchRepository cartridgeBatchRepository;
    private final CurrentUser currentUser;

    public CodeController(ProcessedCaseRepository processedCaseRepository,
                          CartridgeBatchRepository cartridgeBatchRepository, CurrentUser currentUser) {
        this.processedCaseRepository = processedCaseRepository;
        this.cartridgeBatchRepository = cartridgeBatchRepository;
        this.currentUser = currentUser;
    }

    /** @param q what the user typed, e.g. "h-7k3qf"; see {@link ShortCode#parse} */
    @GetMapping("/code")
    public String open(@RequestParam(required = false) String q, RedirectAttributes redirect) {
        return target(ShortCode.parse(q))
                // the target is built from an id of the database, never from the request
                .map(path -> "redirect:" + path)
                .orElseGet(() -> {
                    redirect.addFlashAttribute("error", "Zu diesem Code gibt es keinen Eintrag.");
                    return "redirect:/";
                });
    }

    private Optional<String> target(ShortCode code) {
        if (code == null) {
            return Optional.empty();
        }
        // without the letter for the kind both are tried, case batches first
        if (code.kind() != ShortCode.Kind.CARTRIDGES) {
            Optional<String> cases = processedCaseRepository.findByCode(code.value())
                    .map(batch -> "/processed-cases/" + batch.getId() + "/edit");
            if (cases.isPresent()) {
                return cases;
            }
        }
        if (code.kind() != ShortCode.Kind.CASES) {
            return cartridgeBatchRepository.findByCode(code.value())
                    // the slip of a step of a ladder leads to the ladder
                    .map(batch -> batch.getLadder() != null ? "/ladders/" + batch.getLadder() + "/edit"
                            : "/cartridge-batches/" + batch.getId() + "/edit");
        }
        return Optional.empty();
    }
}
