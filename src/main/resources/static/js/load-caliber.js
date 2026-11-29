/*
 * Load form: the caliber is chosen first and decides which casings and bullets are offered.
 * Casing options carry their caliber (data-caliber), bullet options their diameter in meters (data-diameter);
 * the caliber options carry the bullet diameter of the caliber, the caliber select how far a bullet may be off
 * (data-tolerance). A caliber without a diameter takes any bullet.
 * Without a caliber the two selects are switched off. A choice that does not fit the new caliber is dropped.
 * The server checks the same, so the form also works without JavaScript.
 */
(function () {
    'use strict';
    var caliber = document.getElementById('caliber');
    var casing = document.getElementById('casing');
    var bullet = document.getElementById('bullet');
    if (!caliber || !casing || !bullet) {
        return;
    }
    var tolerance = Number(caliber.dataset.tolerance) || 0;

    // shows the options that fit, hides groups without any, and drops a choice that is no longer offered
    function offer(select, fits, enabled) {
        select.querySelectorAll('option').forEach(function (option) {
            if (option.value === '') {
                return;
            }
            var show = enabled && fits(option);
            option.hidden = !show;
            option.disabled = !show;
            if (!show && option.selected) {
                select.value = '';
            }
        });
        select.querySelectorAll('optgroup').forEach(function (group) {
            group.hidden = !group.querySelector('option:not([hidden])');
        });
        select.disabled = !enabled;
    }

    function update() {
        var chosen = caliber.options[caliber.selectedIndex];
        var enabled = caliber.value !== '';
        var diameter = chosen && chosen.dataset.diameter ? Number(chosen.dataset.diameter) : NaN;
        offer(casing, function (option) {
            return option.dataset.caliber === caliber.value;
        }, enabled);
        offer(bullet, function (option) {
            return isNaN(diameter) || Math.abs(Number(option.dataset.diameter) - diameter) <= tolerance + 1e-12;
        }, enabled);
    }

    // a form that is locked or read-only stays as the server made it
    if (caliber.closest('fieldset:disabled')) {
        return;
    }
    caliber.addEventListener('change', update);
    update();
})();
