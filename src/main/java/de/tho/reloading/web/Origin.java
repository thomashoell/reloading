package de.tho.reloading.web;

import java.util.regex.Pattern;

/**
 * Where a form was opened from, so it can go back there when it is done instead of to its own list: the list or
 * the entry the user was looking at. The address travels with the form as the parameter "from".
 * <p>
 * It comes from the request, so only what is plainly a page of this application counts: a list or an entry of
 * the user data, with a query of ordinary characters. Anything else is dropped, and the form goes where it
 * always went.
 */
public final class Origin {

    private static final Pattern PAGE = Pattern.compile(
            "/(loads|cartridge-batches|ladders|velocity-series|processed-cases)"
                    + "(/[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}/edit)?"
                    + "(\\?[A-Za-z0-9=&%._+-]{0,300})?");

    private Origin() {
    }

    /** The address if it is a page to go back to; else null. */
    public static String of(String from) {
        return from != null && PAGE.matcher(from).matches() ? from : null;
    }
}
