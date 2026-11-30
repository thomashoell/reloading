/*
 * Load form: the caliber is chosen first. Without it casing and bullet are switched off; casings and bullets are
 * searched among those that fit it (search-select.js sends it along, data-search-filter="caliber"). A casing or
 * bullet chosen for another caliber is dropped when the caliber changes. The server checks the same.
 */
(function () {
    'use strict';

    function init() {
        var caliber = document.querySelector('select[name="caliber"]');
        var dependents = ['casing', 'bullet']
            .map(function (name) {
                return document.querySelector('select[name="' + name + '"]');
            })
            .filter(Boolean);
        // a form that is locked or read-only stays as the server made it
        if (!caliber || caliber.closest('fieldset:disabled')) {
            return;
        }
        var last = caliber.value;

        function clear(select) {
            Array.prototype.slice.call(select.options).forEach(function (option) {
                if (option.value !== '') {
                    option.remove();
                }
            });
            select.value = '';
            select.dispatchEvent(new Event('change', {bubbles: true}));
        }

        function update() {
            dependents.forEach(function (select) {
                select.disabled = caliber.value === '';
            });
        }

        caliber.addEventListener('change', function () {
            if (caliber.value !== last) {
                dependents.forEach(clear);
                last = caliber.value;
            }
            update();
        });
        update();
    }

    // after search-select.js, which also waits for the document
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
