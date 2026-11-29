// Casing lot form: only bought cases have a lot number. With another origin chosen the field is switched off;
// the server ignores it then anyway.
(function () {
    'use strict';
    var lotNumber = document.getElementById('lotNumber');
    var kinds = document.querySelectorAll('input[name="kind"]');
    if (!lotNumber || kinds.length === 0) {
        return;
    }
    function update() {
        var known = document.getElementById('kind-known');
        lotNumber.disabled = !(known && known.checked);
    }
    kinds.forEach(function (kind) {
        kind.addEventListener('change', update);
    });
    update();
})();
