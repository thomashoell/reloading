// Trash page: the box in the head ticks or unticks all rows.
(function () {
    'use strict';
    var all = document.getElementById('trash-all');
    if (!all) {
        return;
    }
    var boxes = document.querySelectorAll('input[name="refs"]');
    all.addEventListener('change', function () {
        boxes.forEach(function (box) {
            box.checked = all.checked;
        });
    });
    boxes.forEach(function (box) {
        box.addEventListener('change', function () {
            var ticked = Array.prototype.filter.call(boxes, function (b) { return b.checked; }).length;
            all.checked = ticked === boxes.length;
            all.indeterminate = ticked > 0 && ticked < boxes.length;
        });
    });
})();
