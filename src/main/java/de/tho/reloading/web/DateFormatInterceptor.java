package de.tho.reloading.web;

import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.DateFormats;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Formats the dates of a request in the format the user chose, see {@link DateFormats}: set before the controller,
 * removed after the page is rendered, so the next request on this thread starts without it.
 */
@Component
public class DateFormatInterceptor implements HandlerInterceptor {

    private final CurrentUser currentUser;

    public DateFormatInterceptor(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            DateFormats.set(currentUser.get().getDateFormat());
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception exception) {
        DateFormats.clear();
    }
}
