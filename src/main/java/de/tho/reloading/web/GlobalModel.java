package de.tho.reloading.web;

import de.tho.reloading.utility.UserRole;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.user.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.List;

/**
 * Model attributes every page needs. Looking up the current user also creates the application user
 * on the first request after the first login.
 */
@ControllerAdvice(basePackageClasses = GlobalModel.class)
public class GlobalModel {

    private static final List<String> MASTER_DATA_PATHS =
            List.of("/manufacturers", "/calibers", "/casings", "/bullets", "/powders", "/primers");

    private final CurrentUser currentUser;

    public GlobalModel(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    @ModelAttribute("user")
    public AppUser user() {
        return currentUser.get();
    }

    /**
     * The format of dates of the user, for dates formatted on the page ({@code #temporals.format(day, datePattern)})
     * and for the date fields, see static/js/date-field.js.
     */
    @ModelAttribute("dateFormat")
    public de.tho.reloading.utility.DateFormat dateFormat() {
        return currentUser.get().getDateFormat();
    }

    /** What the user may do, for the label next to the name. */
    @ModelAttribute("role")
    public UserRole role() {
        return currentUser.role();
    }

    /** Whether the user may create and change data; pages only offer what the user may do. */
    @ModelAttribute("canEdit")
    public boolean canEdit() {
        return currentUser.role().includes(UserRole.EDITOR);
    }

    /**
     * Pages about one entry are read-only if the user may not change it, see {@link Access#viewing}; that
     * overwrites this. Everything else can be changed by whoever gets to see it.
     */
    @ModelAttribute("readOnly")
    public boolean readOnly() {
        return false;
    }

    /** Whether the user may also change what belongs to others. */
    @ModelAttribute("admin")
    public boolean admin() {
        return currentUser.role().includes(UserRole.ADMIN);
    }

    /** Path of the current page without the context path, for marking the current entry of the navigation. */
    @ModelAttribute("currentPath")
    public String currentPath(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    /** The current page with what its address asks for, for a form that comes back to it, see {@link Origin}. */
    @ModelAttribute("currentUrl")
    public String currentUrl(HttpServletRequest request) {
        String query = request.getQueryString();
        return currentPath(request) + (query == null || query.isBlank() ? "" : "?" + query);
    }

    /** Section of the navigation the current page belongs to: home, mydata, masterdata, settings or empty. */
    @ModelAttribute("navSection")
    public String navSection(HttpServletRequest request) {
        String path = currentPath(request);
        if (path.isEmpty() || path.equals("/")) {
            return "home";
        }
        if (path.startsWith("/settings")) {
            return "settings";
        }
        if (path.startsWith("/rifles") || path.contains("-lots") || path.startsWith("/processed-cases")
                || path.startsWith("/loads") || path.startsWith("/cartridge-batches")
                || path.startsWith("/velocity-series") || path.startsWith("/trash")
                || path.startsWith("/lands-measurements") || path.startsWith("/tricklers")
                || path.startsWith("/targets")) {
            return "mydata";
        }
        return MASTER_DATA_PATHS.stream().anyMatch(path::startsWith) ? "masterdata" : "";
    }
}
