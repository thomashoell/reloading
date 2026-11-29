/*
 * Length fields with a unit that can be switched: one input, and next to it the unit as a button. A click
 * switches between millimeters and inches and converts the value in the input.
 *
 * The server always gets millimeters. The input in the markup is a plain millimeter field with a name, so the
 * form works without JavaScript. This script moves the name to a hidden input that holds the millimeters and
 * turns the visible input into a view of it in the chosen unit. Switching the unit never changes the length:
 * the millimeters stay as they are, only what is typed changes them.
 *
 * Markup: a container with data-length-field holding the <input>, an element with data-length-unit (becomes
 * the button) and optionally one with data-length-other (shows the length in the other unit).
 * data-unit="in" on the container starts in inches; data-mm-decimals sets how fine millimeters are shown
 * (default 2), inches are shown with 4 decimals.
 */
(function () {
    'use strict';

    var MM_PER_INCH = 25.4;
    var INCH_DECIMALS = 4;
    // what is sent: fine enough to carry any length typed in inches
    var STORED_DECIMALS = 4;
    var NAMES = { mm: 'Millimeter', 'in': 'Zoll' };

    // trailing zeros and float noise off: 203.20000000000002 -> "203.2"
    function tidy(value, decimals) {
        return String(parseFloat(value.toFixed(decimals)));
    }

    function connect(field) {
        var input = field.querySelector('input[name]');
        var label = field.querySelector('[data-length-unit]');
        if (!input || !label) {
            return;
        }
        var other = field.querySelector('[data-length-other]');
        var mmDecimals = parseInt(field.getAttribute('data-mm-decimals'), 10);
        if (isNaN(mmDecimals)) {
            mmDecimals = 2;
        }
        var unit = 'mm';

        // the hidden input takes over the name and holds millimeters; '' for an empty or unreadable input
        var hidden = document.createElement('input');
        hidden.type = 'hidden';
        hidden.name = input.name;
        hidden.value = input.value;
        input.removeAttribute('name');
        input.parentNode.insertBefore(hidden, input);

        var button = document.createElement('button');
        button.type = 'button';
        button.className = 'btn btn-outline-secondary lb-unit';
        label.parentNode.replaceChild(button, label);

        function millimeters() {
            return hidden.value === '' ? NaN : Number(hidden.value);
        }

        // the length in the unit that is not chosen, below the input
        function showOther() {
            if (!other) {
                return;
            }
            var mm = millimeters();
            other.textContent = !isFinite(mm) ? ''
                : '= ' + (unit === 'mm' ? tidy(mm / MM_PER_INCH, INCH_DECIMALS) + ' in' : tidy(mm, mmDecimals) + ' mm');
        }

        // after the unit changed: the input shows the same length in the new unit
        function show() {
            var mm = millimeters();
            if (isFinite(mm)) {
                input.value = unit === 'mm' ? tidy(mm, Math.max(mmDecimals, STORED_DECIMALS))
                    : tidy(mm / MM_PER_INCH, INCH_DECIMALS);
            }
            var next = unit === 'mm' ? 'in' : 'mm';
            button.textContent = unit;
            button.setAttribute('aria-label', 'Einheit ' + NAMES[unit] + ', umschalten auf ' + NAMES[next]);
            button.title = 'Auf ' + NAMES[next] + ' umschalten';
            showOther();
        }

        // what is typed is left alone, or "71.10" could never become "71.105"
        input.addEventListener('input', function () {
            var text = input.value.trim();
            var number = Number(text);
            if (text === '' || !isFinite(number)) {
                hidden.value = '';
            } else {
                hidden.value = unit === 'mm' ? text : tidy(number * MM_PER_INCH, STORED_DECIMALS);
            }
            showOther();
        });
        button.addEventListener('click', function () {
            unit = unit === 'mm' ? 'in' : 'mm';
            show();
            input.focus();
        });

        if (field.getAttribute('data-unit') === 'in') {
            unit = 'in';
        }
        show();
    }

    function init() {
        document.querySelectorAll('[data-length-field]').forEach(connect);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
