/*
 * A button that opens the print dialog of the browser. Without JavaScript the page still prints with the
 * print command of the browser.
 *
 * Markup: <button type="button" data-print>
 */
(function () {
    'use strict';

    function init() {
        document.querySelectorAll('[data-print]').forEach(function (button) {
            button.addEventListener('click', function () {
                window.print();
            });
        });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
