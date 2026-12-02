// Casing lot form: only bought cases have a lot number. With another origin chosen the field is switched off;
// the server ignores it then anyway. Manufacturer, caliber and designation of factory ammunition without a casing
// of the master data are only shown for cases of factory ammunition.
(function () {
    'use strict';
    var lotNumber = document.getElementById('lotNumber');
    var kinds = document.querySelectorAll('input[name="kind"]');
    if (!lotNumber || kinds.length === 0) {
        return;
    }
    var factoryProduct = document.getElementById('factory-product');
    function update() {
        var known = document.getElementById('kind-known');
        var factory = document.getElementById('kind-factory');
        lotNumber.disabled = !(known && known.checked);
        if (factoryProduct) {
            factoryProduct.hidden = !(factory && factory.checked);
        }
    }
    kinds.forEach(function (kind) {
        kind.addEventListener('change', update);
    });
    update();
})();
