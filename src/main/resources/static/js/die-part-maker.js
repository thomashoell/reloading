/*
 * Bushings and mandrels in the form of a processed case.
 *
 * Asked for only with a fitting die: a container with data-part-field="<id of the die select>" is shown while a
 * die is chosen there; with data-part-takes="bushing" only while the chosen die says so (data-takes="bushing" on
 * its option). A part that was stored stays shown on load, the server tells whether it still fits.
 *
 * Made for the dies of their manufacturer: a select with data-maker-of="<id of the die select>" offers only the
 * parts whose manufacturer (data-maker on the option) is the one of the chosen die. A part or die without a
 * manufacturer fits any.
 *
 * A chosen part that no longer fits or is no longer asked for is unset. Without JavaScript every part is offered
 * and the server checks the same.
 */
(function () {
    'use strict';

    function chosen(dies) {
        var option = dies.selectedOptions[0];
        return option && option.value ? option : null;
    }

    function connectMaker(parts) {
        var dies = document.getElementById(parts.dataset.makerOf);
        if (!dies) {
            return;
        }
        function update(initial) {
            var die = chosen(dies);
            var maker = die && die.dataset.maker;
            Array.prototype.forEach.call(parts.options, function (option) {
                var fits = !option.value || !maker || !option.dataset.maker || option.dataset.maker === maker;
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

    function connectField(field) {
        var dies = document.getElementById(field.dataset.partField);
        var parts = field.querySelector('select');
        if (!dies || !parts) {
            return;
        }
        function update(initial) {
            var die = chosen(dies);
            var asked = !!die && (!field.dataset.partTakes || die.dataset.takes === field.dataset.partTakes);
            if (!asked && !initial) {
                parts.value = '';
            }
            field.hidden = !asked && !parts.value;
        }
        dies.addEventListener('change', function () {
            update(false);
        });
        update(true);
    }

    function init() {
        document.querySelectorAll('select[data-maker-of]').forEach(connectMaker);
        document.querySelectorAll('[data-part-field]').forEach(connectField);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
