// Case batch form: cases of factory ammunition have been fired once before they are reloaded for the first
// time. Choosing such a lot (option with data-factory) turns "fired 0 times" into 1; any other number stays.
(function () {
    'use strict';
    var lot = document.getElementById('casingLot');
    var timesFired = document.getElementById('timesFired');
    if (!lot || !timesFired) {
        return;
    }
    lot.addEventListener('change', function () {
        var option = lot.options[lot.selectedIndex];
        if (option && option.dataset.factory === 'true' && (timesFired.value === '' || timesFired.value === '0')) {
            timesFired.value = '1';
        }
    });
})();
