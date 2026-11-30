/*
 * Ladders (Ladeleitern).
 *
 * Recipe: the powder charge only counts for a ladder of seating depths ([data-ladder-fixed]); it is hidden while
 * the steps are powder charges.
 *
 * Steps: [data-ladder-generator] fills the steps from start, increment, count and cartridges per step into the
 * text fields of the [data-series-grid] next to it and tells the grid to load them (event series-grid:load). The
 * steps can be changed in the table afterwards. Without JavaScript the generator stays hidden.
 */
(function () {
    'use strict';

    function number(text) {
        var value = Number(String(text).trim().replace(',', '.'));
        return text !== '' && isFinite(value) ? value : null;
    }

    function decimals(text) {
        var match = String(text).trim().replace(',', '.').match(/\.(\d+)$/);
        return match ? match[1].length : 0;
    }

    function recipe() {
        var choice = document.querySelector('[data-ladder-variable]');
        if (!choice) {
            return;
        }
        function update() {
            var checked = choice.querySelector('input:checked');
            document.querySelectorAll('[data-ladder-fixed]').forEach(function (field) {
                field.hidden = !checked || checked.value !== field.dataset.ladderFixed;
            });
        }
        choice.addEventListener('change', update);
        update();
    }

    function generator() {
        var box = document.querySelector('[data-ladder-generator]');
        var grid = document.querySelector('[data-series-grid]');
        if (!box || !grid || box.closest('fieldset:disabled')) {
            return;
        }
        box.hidden = false;
        box.querySelector('[data-ladder-generate]').addEventListener('click', function () {
            var startText = box.querySelector('[data-ladder-start]').value;
            var incrementText = box.querySelector('[data-ladder-increment]').value;
            var start = number(startText);
            var increment = number(incrementText);
            var count = parseInt(box.querySelector('[data-ladder-count]').value, 10);
            var perStep = parseInt(box.querySelector('[data-ladder-per-step]').value, 10);
            if (start === null || increment === null || !(count >= 2 && count <= 20) || !(perStep >= 1)) {
                return;
            }
            var places = Math.max(decimals(startText), decimals(incrementText));
            var values = [];
            var quantities = [];
            for (var i = 0; i < count; i++) {
                values.push(String(parseFloat((start + i * increment).toFixed(places))));
                quantities.push(String(perStep));
            }
            var fields = grid.querySelectorAll('textarea');
            fields[0].value = values.join('\n');
            fields[1].value = quantities.join('\n');
            grid.dispatchEvent(new CustomEvent('series-grid:load'));
        });
    }

    function init() {
        recipe();
        generator();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
