/*
 * A button that puts today's date into the date field next to it. Without JavaScript the date field
 * still works on its own.
 *
 * Markup: <input type="date"> and <button type="button" data-today> within the same .input-group.
 */
(function () {
    'use strict';

    function pad(number) {
        return number < 10 ? '0' + number : String(number);
    }

    // local date, not UTC: late in the evening toISOString() is already tomorrow or still yesterday
    function today() {
        var now = new Date();
        return now.getFullYear() + '-' + pad(now.getMonth() + 1) + '-' + pad(now.getDate());
    }

    function init() {
        document.querySelectorAll('[data-today]').forEach(function (button) {
            var group = button.closest('.input-group');
            var field = group && group.querySelector('input[type="date"]');
            if (!field) {
                return;
            }
            button.addEventListener('click', function () {
                field.value = today();
                field.dispatchEvent(new Event('change', {bubbles: true}));
                // the text field in the format of the user, if there is one (date-field.js)
                (field.lbDateText || field).focus();
            });
        });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
