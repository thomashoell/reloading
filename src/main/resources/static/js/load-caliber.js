/*
 * The form of a recipe (load or ladder): the caliber may be chosen first, then the case batches and bullet lots
 * ([data-caliber-of="caliber"], their options carry the calibers they fit in data-calibers) offer only those that
 * fit it, and what was chosen and does not fit is dropped. Otherwise the caliber follows from what is chosen: the
 * caliber of the case batch, or of a bullet lot that fits only one. Without JavaScript everything is offered and
 * the server checks the same.
 */
(function () {
    'use strict';

    function calibersOf(select) {
        var option = select.selectedOptions[0];
        return option && option.value && option.dataset.calibers ? option.dataset.calibers.split(' ') : [];
    }

    function init() {
        var caliber = document.querySelector('select[name="caliber"]');
        // a form that is locked or read-only stays as the server made it
        if (!caliber || caliber.closest('fieldset:disabled')) {
            return;
        }
        var dependents = Array.prototype.slice.call(document.querySelectorAll('select[data-caliber-of="caliber"]'));

        function narrow(drop) {
            var chosen = caliber.value;
            dependents.forEach(function (select) {
                Array.prototype.forEach.call(select.querySelectorAll('option'), function (option) {
                    if (!option.value) {
                        return;
                    }
                    var fits = !chosen || (option.dataset.calibers || '').split(' ').indexOf(chosen) >= 0;
                    if (!fits && option.selected && drop) {
                        select.value = '';
                    }
                    var shown = fits || option.selected;
                    option.hidden = !shown;
                    option.disabled = !shown;
                });
                // a group with nothing left in it goes as well
                Array.prototype.forEach.call(select.querySelectorAll('optgroup'), function (group) {
                    group.hidden = !Array.prototype.some.call(group.querySelectorAll('option'), function (option) {
                        return !option.hidden;
                    });
                });
            });
        }

        caliber.addEventListener('change', function () {
            narrow(true);
        });
        dependents.forEach(function (select) {
            select.addEventListener('change', function () {
                var fits = calibersOf(select);
                // the caliber follows from what is chosen, if it is clear
                if (!caliber.value && fits.length === 1 && caliber.querySelector('option[value="' + fits[0] + '"]')) {
                    caliber.value = fits[0];
                    narrow(true);
                }
            });
        });
        narrow(false);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
