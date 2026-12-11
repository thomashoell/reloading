/*
 * A folded section (<details id="...">) opens when the address of the page points at it: "#sources". So a page
 * that comes back to a section after something was changed there shows it, and a link to it unfolds it. Without
 * JavaScript the section stays as the server made it and opens with a click.
 */
(function () {
    'use strict';

    function open() {
        var id = window.location.hash.slice(1);
        var target = id ? document.getElementById(id) : null;
        if (target && target.tagName === 'DETAILS' && !target.open) {
            target.open = true;
            target.scrollIntoView();
        }
    }

    window.addEventListener('hashchange', open);
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', open);
    } else {
        open();
    }
})();
