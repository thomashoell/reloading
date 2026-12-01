/*
 * Bushings and mandrels are made for the dies of their manufacturer: a select with data-maker-of="<id of the die
 * select>" offers only the parts whose manufacturer (data-maker on the option) is the one of the chosen die. A
 * part or die without a manufacturer fits any. A chosen part that no longer fits is unset. Without JavaScript
 * every part is offered and the server checks the same.
 */
(function () {
    'use strict';

    function connect(parts) {
        var dies = document.getElementById(parts.dataset.makerOf);
        if (!dies) {
            return;
        }
        function update(initial) {
            var die = dies.selectedOptions[0];
            var maker = die && die.dataset.maker;
            Array.prototype.forEach.call(parts.options, function (option) {
                var fits = !option.value || !maker || !option.dataset.maker || option.dataset.maker === maker;
                // what was stored stays visible on load, the server tells whether it still fits
                if (!fits && option.selected && !initial) {
                    parts.value = '';
                }
                var shown = fits || option.selected;
                option.hidden = !shown;
                option.disabled = !shown;
            });
        }
        dies.addEventListener('change', function () {
            update(false);
        });
        update(true);
    }

    function init() {
        document.querySelectorAll('select[data-maker-of]').forEach(connect);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
