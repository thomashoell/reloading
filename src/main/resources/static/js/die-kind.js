/*
 * The form of a die: what only counts for one kind ([data-die-only="SIZING"] and the like) is shown while that
 * kind is chosen in [data-die-kind]. Without JavaScript everything is shown, and the server ignores what does
 * not count.
 */
(function () {
    'use strict';

    function init() {
        var choice = document.querySelector('[data-die-kind]');
        if (!choice) {
            return;
        }
        function update() {
            var checked = choice.querySelector('input:checked');
            document.querySelectorAll('[data-die-only]').forEach(function (element) {
                element.hidden = !checked || checked.value !== element.dataset.dieOnly;
            });
        }
        choice.addEventListener('change', update);
        update();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
