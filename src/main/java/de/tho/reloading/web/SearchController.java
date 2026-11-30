package de.tho.reloading.web;

import de.tho.reloading.user.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Searches master data for the select boxes of forms (static/js/search-select.js): the master data has become
 * too large to send every entry with every form. Answers with the first {@link #LIMIT} matches and how many
 * there are in all. Read-only, for every user who is logged in.
 */
@RestController
@RequestMapping("/search")
public class SearchController {

    static final int LIMIT = 20;

    /** One match; text is what the select box shows. */
    public record Item(UUID id, String text, String group, String label) {
    }

    /** @param total how many entries match, of which items holds the first {@link #LIMIT} */
    public record Result(List<Item> items, int total) {
    }

    private final ProductOptions options;
    private final CurrentUser currentUser;

    public SearchController(ProductOptions options, CurrentUser currentUser) {
        this.options = options;
        this.currentUser = currentUser;
    }

    /**
     * @param kind    calibers, casings, bullets, powders or primers
     * @param q       words that all have to occur in the name; blank for all
     * @param caliber casings and bullets: only those that fit this caliber
     */
    @GetMapping("/{kind}")
    public Result search(@PathVariable String kind, @RequestParam(required = false) String q,
                         @RequestParam(required = false) UUID caliber) {
        ProductOptions.Kind what = ProductOptions.Kind.of(kind);
        if (what == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        List<ProductOption> matches = options.search(what, q, caliber, currentUser.get());
        return new Result(matches.stream().limit(LIMIT)
                .map(option -> new Item(option.id(), option.fullName(), option.group(), option.label()))
                .toList(), matches.size());
    }
}
