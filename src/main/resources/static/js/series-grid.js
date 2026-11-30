/*
 * Measurement series as a table, like a spreadsheet: one row per measured thing, one column per value.
 *
 * Markup: a container with data-series-grid holding one <textarea name="..." data-label="..."> per column. The
 * text fields stay in the form (hidden) and are what is sent, one value per line, so the server reads them as
 * before (NumberSeries) and the form works without JavaScript.
 *
 * In the table: Enter or arrow down goes to the next row (a new one at the end), arrow up back; a pasted block
 * from a spreadsheet (lines, cells separated by tabs) fills rows and columns from the cell it is pasted into.
 * There is always an empty row at the end to type into. The foot shows how many values a column has and their
 * median; what is no number is marked. Whoever changes the text fields afterwards sends the container the event
 * series-grid:load, and the table shows what they hold.
 */
(function () {
    'use strict';

    var NUMBER = /^\d{1,6}([.,]\d{1,6})?$/;

    function values(text) {
        return text.split(/[\s;]+/).filter(function (value) {
            return value !== '';
        });
    }

    function median(numbers) {
        if (numbers.length === 0) {
            return null;
        }
        var sorted = numbers.slice().sort(function (a, b) {
            return a - b;
        });
        var middle = Math.floor(sorted.length / 2);
        var value = sorted.length % 2 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
        return String(parseFloat(value.toFixed(4)));
    }

    function enhance(container) {
        var fields = Array.prototype.slice.call(container.querySelectorAll('textarea'));
        if (fields.length === 0) {
            return;
        }
        var table = document.createElement('table');
        var body = document.createElement('tbody');
        var foot = document.createElement('tfoot');
        table.className = 'table table-sm align-middle lb-grid';

        var head = document.createElement('thead');
        var headRow = document.createElement('tr');
        headRow.innerHTML = '<th scope="col" class="lb-grid-number">#</th>';
        fields.forEach(function (field) {
            var th = document.createElement('th');
            th.scope = 'col';
            th.textContent = field.dataset.label || field.name;
            headRow.appendChild(th);
        });
        headRow.appendChild(document.createElement('th'));
        head.appendChild(headRow);
        table.appendChild(head);
        table.appendChild(body);
        table.appendChild(foot);

        function rows() {
            return Array.prototype.slice.call(body.rows);
        }

        function cell(row, column) {
            return rows()[row] ? rows()[row].querySelectorAll('input')[column] : null;
        }

        function renumber() {
            rows().forEach(function (row, index) {
                row.cells[0].textContent = String(index + 1);
                row.querySelectorAll('input').forEach(function (input, column) {
                    input.setAttribute('aria-label', (fields[column].dataset.label || fields[column].name) + ', Zeile ' + (index + 1));
                });
            });
        }

        function addRow(cells) {
            var row = document.createElement('tr');
            var number = document.createElement('td');
            number.className = 'lb-grid-number text-body-secondary';
            row.appendChild(number);
            fields.forEach(function (field, column) {
                var td = document.createElement('td');
                var input = document.createElement('input');
                input.type = 'text';
                input.inputMode = 'decimal';
                input.autocomplete = 'off';
                input.className = 'form-control form-control-sm text-end';
                input.value = cells && cells[column] ? cells[column] : '';
                td.appendChild(input);
                row.appendChild(td);
            });
            var remove = document.createElement('td');
            var button = document.createElement('button');
            button.type = 'button';
            button.className = 'btn btn-link btn-sm text-body-secondary p-0';
            button.textContent = '×';
            button.title = 'Zeile entfernen';
            button.setAttribute('aria-label', 'Zeile entfernen');
            button.addEventListener('click', function () {
                row.remove();
                ensureEmptyRow();
                renumber();
                sync();
            });
            remove.appendChild(button);
            row.appendChild(remove);
            body.appendChild(row);
            return row;
        }

        function isEmpty(row) {
            return Array.prototype.every.call(row.querySelectorAll('input'), function (input) {
                return input.value.trim() === '';
            });
        }

        function ensureEmptyRow() {
            var all = rows();
            if (all.length === 0 || !isEmpty(all[all.length - 1])) {
                addRow();
            }
        }

        // the text fields get what the table holds; the foot what it comes to
        function sync() {
            foot.innerHTML = '';
            var row = document.createElement('tr');
            row.innerHTML = '<td></td>';
            fields.forEach(function (field, column) {
                var texts = [];
                var numbers = [];
                rows().forEach(function (tr) {
                    var input = tr.querySelectorAll('input')[column];
                    var text = input.value.trim();
                    var valid = text === '' || NUMBER.test(text);
                    input.classList.toggle('is-invalid', !valid);
                    if (text !== '') {
                        texts.push(text);
                        if (valid) {
                            numbers.push(Number(text.replace(',', '.')));
                        }
                    }
                });
                field.value = texts.join('\n');
                var td = document.createElement('td');
                td.className = 'small text-body-secondary';
                var middle = median(numbers);
                td.textContent = numbers.length + (numbers.length === 1 ? ' Wert' : ' Werte')
                    + (middle === null ? '' : ', Median ' + middle);
                row.appendChild(td);
            });
            row.appendChild(document.createElement('td'));
            foot.appendChild(row);
        }

        function focus(row, column) {
            while (rows().length <= row) {
                addRow();
            }
            renumber();
            var input = cell(row, column);
            if (input) {
                input.focus();
                input.select();
            }
        }

        function position(input) {
            var tr = input.closest('tr');
            return {
                row: rows().indexOf(tr),
                column: Array.prototype.indexOf.call(tr.querySelectorAll('input'), input)
            };
        }

        body.addEventListener('input', function () {
            ensureEmptyRow();
            renumber();
            sync();
        });
        body.addEventListener('keydown', function (event) {
            if (event.target.tagName !== 'INPUT') {
                return;
            }
            var at = position(event.target);
            if (event.key === 'Enter' || event.key === 'ArrowDown') {
                // Enter moves on instead of sending the form
                event.preventDefault();
                focus(at.row + 1, at.column);
            } else if (event.key === 'ArrowUp' && at.row > 0) {
                event.preventDefault();
                focus(at.row - 1, at.column);
            }
        });
        body.addEventListener('paste', function (event) {
            if (event.target.tagName !== 'INPUT' || !event.clipboardData) {
                return;
            }
            var text = event.clipboardData.getData('text');
            if (!/[\t\r\n]/.test(text.trim())) {
                return;
            }
            event.preventDefault();
            var at = position(event.target);
            var lines = text.replace(/\r/g, '').split('\n');
            while (lines.length > 0 && lines[lines.length - 1].trim() === '') {
                lines.pop();
            }
            lines.forEach(function (line, offset) {
                while (rows().length <= at.row + offset) {
                    addRow();
                }
                line.split('\t').forEach(function (value, shift) {
                    var input = cell(at.row + offset, at.column + shift);
                    if (input) {
                        input.value = value.trim();
                    }
                });
            });
            ensureEmptyRow();
            renumber();
            sync();
        });

        // what the text fields hold becomes the rows; again whenever the container gets series-grid:load
        function load() {
            body.innerHTML = '';
            var columns = fields.map(function (field) {
                return values(field.value);
            });
            var count = Math.max.apply(null, columns.map(function (column) {
                return column.length;
            }));
            for (var row = 0; row < count; row++) {
                addRow(columns.map(function (column) {
                    return column[row] || '';
                }));
            }
            ensureEmptyRow();
            renumber();
            sync();
        }

        fields.forEach(function (field) {
            field.hidden = true;
        });
        container.appendChild(table);
        container.addEventListener('series-grid:load', load);
        load();
    }

    function init() {
        document.querySelectorAll('[data-series-grid]').forEach(function (container) {
            // a form that can't be changed shows the values as they are
            if (!container.closest('fieldset:disabled')) {
                enhance(container);
            }
        });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
