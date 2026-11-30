/*
 * Select boxes for large master data: the server only sends the chosen entry, everything else is searched while
 * typing (SearchController, GET /search/<kind>?q=...).
 *
 * Markup: <select data-search="/search/bullets" [data-search-filter="caliber"]> with an empty option and at most
 * the chosen one. The select stays in the form (hidden) and is what is sent; a text input with a list of
 * matches takes its place on the page. data-search-filter names another select whose value is sent along
 * (e.g. only bullets that fit the caliber). The input follows the select: a "change" on the select (also one
 * fired by another script) shows its chosen entry, and disabling the select disables the input.
 */
(function () {
    'use strict';

    var DELAY = 200;
    var counter = 0;

    function enhance(select) {
        var id = select.id || 'search-select-' + (++counter);
        var list = document.createElement('ul');
        var input = document.createElement('input');
        var wrapper = document.createElement('div');
        var status = document.createElement('div');
        var timer = null;
        var request = 0;
        var active = -1;
        var items = [];

        wrapper.className = 'lb-search';
        input.type = 'search';
        input.className = select.className.replace('form-select', 'form-control');
        input.autocomplete = 'off';
        input.placeholder = 'Tippen, um zu suchen …';
        input.setAttribute('role', 'combobox');
        input.setAttribute('aria-autocomplete', 'list');
        input.setAttribute('aria-expanded', 'false');
        input.setAttribute('aria-controls', id + '-list');
        if (select.getAttribute('aria-describedby')) {
            input.setAttribute('aria-describedby', select.getAttribute('aria-describedby'));
        }
        list.id = id + '-list';
        list.className = 'dropdown-menu lb-search-list';
        list.setAttribute('role', 'listbox');
        status.className = 'visually-hidden';
        status.setAttribute('role', 'status');

        // the label points to the input from now on; the select keeps its name and is what the form sends
        select.id = id + '-value';
        input.id = id;
        select.hidden = true;
        select.setAttribute('aria-hidden', 'true');
        select.tabIndex = -1;
        select.parentNode.insertBefore(wrapper, select);
        wrapper.appendChild(input);
        wrapper.appendChild(list);
        wrapper.appendChild(status);
        wrapper.appendChild(select);

        function chosenText() {
            var option = select.options[select.selectedIndex];
            return option && option.value !== '' ? option.text : '';
        }

        function close() {
            list.classList.remove('show');
            input.setAttribute('aria-expanded', 'false');
            input.removeAttribute('aria-activedescendant');
            active = -1;
        }

        function choose(item) {
            Array.prototype.slice.call(select.options).forEach(function (option) {
                if (option.value !== '') {
                    option.remove();
                }
            });
            if (item) {
                var option = new Option(item.text, item.id, true, true);
                select.add(option);
            }
            select.value = item ? item.id : '';
            close();
            select.dispatchEvent(new Event('change', {bubbles: true}));
        }

        function highlight(index) {
            var entries = list.querySelectorAll('[role="option"]');
            entries.forEach(function (entry, i) {
                entry.classList.toggle('active', i === index);
                entry.setAttribute('aria-selected', i === index ? 'true' : 'false');
            });
            active = index;
            if (index >= 0 && entries[index]) {
                input.setAttribute('aria-activedescendant', entries[index].id);
                entries[index].scrollIntoView({block: 'nearest'});
            }
        }

        function render(result) {
            items = result.items;
            list.innerHTML = '';
            items.forEach(function (item, index) {
                var entry = document.createElement('li');
                entry.id = id + '-option-' + index;
                entry.className = 'dropdown-item';
                entry.setAttribute('role', 'option');
                entry.textContent = item.text;
                // mousedown, not click: it comes before the input loses its focus
                entry.addEventListener('mousedown', function (event) {
                    event.preventDefault();
                    choose(item);
                    input.value = item.text;
                });
                list.appendChild(entry);
            });
            if (items.length === 0) {
                var none = document.createElement('li');
                none.className = 'dropdown-item-text text-body-secondary';
                none.textContent = 'Kein Treffer';
                list.appendChild(none);
            } else if (result.total > items.length) {
                var more = document.createElement('li');
                more.className = 'dropdown-item-text small text-body-secondary';
                more.textContent = (result.total - items.length) + ' weitere – genauer suchen';
                list.appendChild(more);
            }
            status.textContent = result.total === 0 ? 'Kein Treffer' : result.total + ' Treffer';
            list.classList.add('show');
            input.setAttribute('aria-expanded', 'true');
            highlight(items.length > 0 ? 0 : -1);
        }

        function search() {
            var params = new URLSearchParams({q: input.value.trim()});
            var filter = select.dataset.searchFilter;
            if (filter) {
                var other = document.querySelector('select[name="' + filter + '"]');
                if (other && other.value) {
                    params.set(filter, other.value);
                }
            }
            var mine = ++request;
            fetch(select.dataset.search + '?' + params.toString(), {headers: {Accept: 'application/json'}})
                .then(function (response) {
                    if (!response.ok) {
                        throw new Error(response.status);
                    }
                    return response.json();
                })
                .then(function (result) {
                    // an older answer that arrives late is ignored
                    if (mine === request && document.activeElement === input) {
                        render(result);
                    }
                })
                .catch(function () {
                    close();
                });
        }

        input.addEventListener('input', function () {
            clearTimeout(timer);
            if (input.value.trim() === '' && select.value !== '') {
                choose(null);
            }
            timer = setTimeout(search, DELAY);
        });
        input.addEventListener('focus', function () {
            input.select();
            search();
        });
        input.addEventListener('keydown', function (event) {
            var open = list.classList.contains('show');
            if (event.key === 'ArrowDown') {
                event.preventDefault();
                if (!open) {
                    search();
                } else if (items.length > 0) {
                    highlight(Math.min(active + 1, items.length - 1));
                }
            } else if (event.key === 'ArrowUp' && open) {
                event.preventDefault();
                highlight(Math.max(active - 1, 0));
            } else if (event.key === 'Enter' && open && active >= 0) {
                // Enter picks the highlighted match instead of sending the form
                event.preventDefault();
                choose(items[active]);
                input.value = items[active] ? items[active].text : '';
            } else if (event.key === 'Escape' && open) {
                event.preventDefault();
                close();
                input.value = chosenText();
            }
        });
        input.addEventListener('blur', function () {
            close();
            // what was typed but not chosen is dropped
            input.value = chosenText();
        });

        // other scripts change the select (load-caliber.js) or switch it off
        select.addEventListener('change', function () {
            if (document.activeElement !== input) {
                input.value = chosenText();
            }
        });
        new MutationObserver(function () {
            input.disabled = select.disabled;
        }).observe(select, {attributes: true, attributeFilter: ['disabled']});
        input.disabled = select.disabled;
        input.value = chosenText();
    }

    function init() {
        document.querySelectorAll('select[data-search]').forEach(function (select) {
            // a read-only or locked form stays as the server made it
            if (!select.closest('fieldset:disabled')) {
                enhance(select);
            }
        });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
