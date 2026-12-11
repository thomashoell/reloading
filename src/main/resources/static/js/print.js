/*
 * A button that opens the print dialog of the browser. Without JavaScript the page still prints with the
 * print command of the browser.
 *
 * Markup: <button type="button" data-print>
 *
 * And a link that closes the window the page was opened in: <a href="..." data-close>. Where the browser does
 * not let a page close its window, the link is followed as usual.
 */
(function () {
    'use strict';

    function init() {
        document.querySelectorAll('[data-print]').forEach(function (button) {
            button.addEventListener('click', function () {
                window.print();
            });
        });
        document.querySelectorAll('[data-close]').forEach(function (link) {
            link.addEventListener('click', function () {
                window.close();
            });
        });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
