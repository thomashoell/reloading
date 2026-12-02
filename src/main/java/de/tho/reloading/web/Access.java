package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.repository.AppUserRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Who may see and change whose data:
 * <ul>
 *   <li>everybody who is logged in sees the data of every user,</li>
 *   <li>an editor creates data and changes their own,</li>
 *   <li>an administrator also changes the data of others.</li>
 * </ul>
 * Data stays with its owner: an entry only points to entries of the same owner, whoever changes it. So a page
 * about an entry works with the data of the owner of that entry, not with the data of whoever looks at it.
 * For that, the methods here return the owner the way the current user sees them: {@link AppUser} with the id
 * and the name of the owner and the units of the current user.
 * <p>
 * Lists show the own data unless the request asks for everybody's with {@code scope=all}.
 */
@Component
public class Access {

    /** Value of the request parameter scope that asks for the data of every user. */
    public static final String ALL = "all";

    private final CurrentUser currentUser;
    private final AppUserRepository users;

    public Access(CurrentUser currentUser, AppUserRepository users) {
        this.currentUser = currentUser;
        this.users = users;
    }

    /** Whether the current user may change entries of this owner. */
    public boolean mayChange(UUID owner) {
        UserRole role = currentUser.role();
        return role.includes(UserRole.ADMIN)
                || role.includes(UserRole.EDITOR) && currentUser.id().equals(owner);
    }

    /**
     * For a page that shows an entry of this owner. Tells the page whether it is read-only and whose entry it
     * is: model attributes readOnly, and dataOwner with the name of the owner if it is somebody else.
     *
     * @return the owner as the current user sees them
     */
    public AppUser viewing(UUID owner, Model model) {
        AppUser scope = scope(owner);
        model.addAttribute("readOnly", !mayChange(owner));
        model.addAttribute("dataOwner", currentUser.id().equals(owner) ? null : scope.getDisplayName());
        return scope;
    }

    /**
     * For a request that changes an entry of this owner; refused with 403 if the current user may not.
     *
     * @return the owner as the current user sees them
     */
    public AppUser changing(UUID owner) {
        if (!mayChange(owner)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return scope(owner);
    }

    /** Like {@link #changing(UUID)}, for a request that may show the form again, see {@link #viewing}. */
    public AppUser changing(UUID owner, Model model) {
        changing(owner);
        return viewing(owner, model);
    }

    /** This owner as the current user sees them: id and names of the owner, units and date format of the current user. */
    public AppUser scope(UUID owner) {
        AppUser current = currentUser.get();
        if (current.getId().equals(owner)) {
            return current;
        }
        AppUser other = users.findById(owner).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        AppUser scope = new AppUser();
        scope.setId(other.getId());
        scope.setSubject(other.getSubject());
        scope.setUsername(other.getUsername());
        scope.setFirstName(other.getFirstName());
        scope.setLastName(other.getLastName());
        scope.setWeightUnit(current.getWeightUnit());
        scope.setLengthUnit(current.getLengthUnit());
        scope.setDateFormat(current.getDateFormat());
        return scope;
    }

    /**
     * The rows of a list whose entries may belong to several owners. Names of rifles, lots and the like are
     * looked up per owner, so the rows are built owner by owner and put back into the order of the entries.
     *
     * @param build builds the rows of entries of one owner, given that owner as the current user sees them
     */
    public <T, R> List<R> rows(List<T> entries, Function<T, UUID> owner, Function<T, UUID> id,
                               Function<R, UUID> rowId, BiFunction<List<T>, AppUser, List<R>> build) {
        Map<UUID, List<T>> byOwner = new LinkedHashMap<>();
        entries.forEach(entry -> byOwner.computeIfAbsent(owner.apply(entry), key -> new java.util.ArrayList<>()).add(entry));
        Map<UUID, R> built = new HashMap<>();
        byOwner.forEach((key, group) -> build.apply(group, scope(key)).forEach(row -> built.put(rowId.apply(row), row)));
        return entries.stream().map(entry -> built.get(id.apply(entry))).toList();
    }

    /**
     * Tells a list whose entries it shows: model attributes scopeAll, owners (row id to the name of the owner)
     * and foreignRows (ids of the rows that belong to somebody else).
     */
    public <T> void describe(Model model, boolean all, List<T> entries, Function<T, UUID> id, Function<T, UUID> owner) {
        UUID current = currentUser.id();
        Map<UUID, String> names = new HashMap<>();
        Map<UUID, String> owners = new HashMap<>();
        Set<UUID> foreign = new HashSet<>();
        for (T entry : entries) {
            UUID entryOwner = owner.apply(entry);
            owners.put(id.apply(entry), names.computeIfAbsent(entryOwner, key -> scope(key).getDisplayName()));
            if (!current.equals(entryOwner)) {
                foreign.add(id.apply(entry));
            }
        }
        model.addAttribute("scopeAll", all);
        model.addAttribute("owners", owners);
        model.addAttribute("foreignRows", foreign);
    }

    /** The filters of a list for the links to its other pages; more can be added. */
    public static Map<String, Object> filters(boolean all) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("scope", all ? ALL : null);
        return filters;
    }
}
