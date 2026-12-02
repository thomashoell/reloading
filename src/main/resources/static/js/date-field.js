/*
 * Date fields in the format the user chose in the settings instead of the one the browser makes of its language.
 * The format comes from <meta name="lb-date-format" content="dd.MM.yyyy" data-placeholder="TT.MM.JJJJ">.
 *
 * Every <input type="date"> gets a text field in front of it that shows and takes the date in that format; the
 * date field itself stays, hidden, and is what the form sends (yyyy-MM-dd, as before). A button next to it opens
 * the calendar of the browser. A date that can't be read keeps the form from being sent and says how to type it.
 * Without JavaScript, or without the meta element, the browser's own date field is used.
 */
(function () {
    'use strict';

    var CALENDAR = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" '
        + 'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">'
        + '<rect x="3" y="4" width="18" height="18" rx="2"/><path d="M16 2v4M8 2v4M3 10h18"/></svg>';

    function pad(number) {
        return number < 10 ? '0' + number : String(number);
    }

    function setup(pattern, placeholder) {
        // the order of day, month and year in the pattern, and a pattern to read typed dates with
        var order = [];
        var source = pattern.replace(/[.*+?^${}()|[\]\\/]/g, '\\$&').replace(/yyyy|MM|dd/g, function (token) {
            order.push(token);
            return token === 'yyyy' ? '(\\d{4})' : '(\\d{1,2})';
        });
        var typed = new RegExp('^\\s*' + source + '\\s*$');
        var iso = /^\s*(\d{4})-(\d{1,2})-(\d{1,2})\s*$/;

        function format(value) {
            var match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value || '');
            return match ? pattern.replace('yyyy', match[1]).replace('MM', match[2]).replace('dd', match[3]) : '';
        }

        // the date as yyyy-MM-dd; '' for nothing, null for something that is no date
        function parse(text) {
            if (!text || !text.trim()) {
                return '';
            }
            var year;
            var month;
            var day;
            var match = typed.exec(text);
            if (match) {
                for (var i = 0; i < order.length; i++) {
                    var number = parseInt(match[i + 1], 10);
                    if (order[i] === 'yyyy') {
                        year = number;
                    } else if (order[i] === 'MM') {
                        month = number;
                    } else {
                        day = number;
                    }
                }
            } else if ((match = iso.exec(text))) {
                year = parseInt(match[1], 10);
                month = parseInt(match[2], 10);
                day = parseInt(match[3], 10);
            } else {
                return null;
            }
            var date = new Date(year, month - 1, day);
            if (date.getFullYear() !== year || date.getMonth() !== month - 1 || date.getDate() !== day) {
                return null;
            }
            return year + '-' + pad(month) + '-' + pad(day);
        }

        function message(text) {
            var group = text.closest('.input-group') || text.parentNode;
            var hint = group.parentNode.querySelector('[data-date-hint]');
            if (!hint) {
                hint = document.createElement('div');
                hint.className = 'invalid-feedback d-block';
                hint.setAttribute('data-date-hint', '');
                group.parentNode.insertBefore(hint, group.nextSibling);
            }
            return hint;
        }

        function connect(field) {
            var text = document.createElement('input');
            text.type = 'text';
            text.className = field.className;
            text.placeholder = placeholder;
            text.inputMode = 'numeric';
            text.autocomplete = 'off';
            text.required = field.required;
            text.value = format(field.value);
            ['aria-describedby', 'aria-label'].forEach(function (name) {
                if (field.hasAttribute(name)) {
                    text.setAttribute(name, field.getAttribute(name));
                }
            });
            // the label and everything else that points to the field now finds the text field
            if (field.id) {
                text.id = field.id;
                field.id = field.id + '-calendar';
            }
            field.classList.remove('form-control');
            field.classList.add('lb-date-calendar');
            field.tabIndex = -1;
            field.setAttribute('aria-hidden', 'true');
            field.parentNode.insertBefore(text, field);
            field.lbDateText = text;

            var group = field.parentNode;
            if (!group.classList.contains('input-group')) {
                group = document.createElement('div');
                group.className = 'input-group';
                field.parentNode.insertBefore(group, text);
                group.appendChild(text);
                group.appendChild(field);
            }
            if (typeof field.showPicker === 'function') {
                var button = document.createElement('button');
                button.type = 'button';
                button.className = 'btn btn-outline-secondary';
                button.title = 'Kalender';
                button.setAttribute('aria-label', 'Kalender öffnen');
                button.innerHTML = CALENDAR;
                button.addEventListener('click', function () {
                    try {
                        field.showPicker();
                    } catch (ignored) {
                        // e.g. while the field is switched off
                    }
                });
                group.insertBefore(button, field.nextSibling);
            }

            text.addEventListener('input', function () {
                var value = parse(text.value);
                field.value = value || '';
                text.lbInvalid = value === null;
                if (!text.lbInvalid) {
                    text.classList.remove('is-invalid');
                    var hint = (text.closest('.input-group') || text.parentNode).parentNode.querySelector('[data-date-hint]');
                    if (hint) {
                        hint.remove();
                    }
                }
            });
            text.addEventListener('blur', function () {
                // shown the way it is meant to be typed
                if (!text.lbInvalid && field.value) {
                    text.value = format(field.value);
                }
            });
            // the calendar and the button "Heute" set the date field
            field.addEventListener('change', function () {
                text.value = format(field.value);
                text.lbInvalid = false;
                text.classList.remove('is-invalid');
            });
        }

        document.querySelectorAll('input[type="date"]').forEach(connect);
        // a date that can't be read is not sent as no date
        document.querySelectorAll('form').forEach(function (form) {
            form.addEventListener('submit', function (event) {
                var wrong = Array.prototype.filter.call(form.querySelectorAll('input'), function (input) {
                    return input.lbInvalid && !input.disabled;
                });
                if (wrong.length) {
                    event.preventDefault();
                    wrong.forEach(function (input) {
                        input.classList.add('is-invalid');
                        message(input).textContent = 'Bitte als ' + placeholder + ' eingeben.';
                    });
                    wrong[0].focus();
                }
            });
        });
    }

    function init() {
        var meta = document.querySelector('meta[name="lb-date-format"]');
        if (meta && meta.content) {
            setup(meta.content, meta.getAttribute('data-placeholder') || meta.content);
        }
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
