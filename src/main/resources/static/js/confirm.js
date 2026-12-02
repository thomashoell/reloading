/*
 * Asks before anything is deleted: a form, or the button it is sent with, that has data-confirm="question" is
 * only sent once the question is answered with "Löschen" in a dialog. Without JavaScript it is sent at once.
 */
(function () {
    'use strict';

    var modal = null;
    var pending = null;

    function dialog() {
        if (modal) {
            return modal;
        }
        var element = document.createElement('div');
        element.className = 'modal fade';
        element.id = 'confirm-dialog';
        element.tabIndex = -1;
        element.setAttribute('aria-labelledby', 'confirm-title');
        element.setAttribute('aria-hidden', 'true');
        element.innerHTML =
            '<div class="modal-dialog modal-dialog-centered"><div class="modal-content">' +
            '<div class="modal-header"><h2 class="modal-title h5" id="confirm-title">Wirklich löschen?</h2>' +
            '<button type="button" class="btn-close" data-bs-dismiss="modal" aria-label="Abbrechen"></button></div>' +
            '<div class="modal-body"><p class="mb-0" id="confirm-text"></p></div>' +
            '<div class="modal-footer"><button type="button" class="btn btn-link" data-bs-dismiss="modal">Abbrechen</button>' +
            '<button type="button" class="btn btn-danger" id="confirm-ok">Löschen</button></div>' +
            '</div></div>';
        document.body.appendChild(element);
        element.querySelector('#confirm-ok').addEventListener('click', function () {
            var request = pending;
            pending = null;
            modal.hide();
            if (request) {
                request.form.dataset.confirmed = 'true';
                if (request.submitter && request.form.requestSubmit) {
                    request.form.requestSubmit(request.submitter);
                } else {
                    request.form.submit();
                }
            }
        });
        modal = new bootstrap.Modal(element);
        return modal;
    }

    document.addEventListener('submit', function (event) {
        var form = event.target;
        if (form.dataset.confirmed === 'true') {
            delete form.dataset.confirmed;
            return;
        }
        var submitter = event.submitter || null;
        var question = (submitter && submitter.dataset.confirm) || form.dataset.confirm;
        // a button of the form without a question of its own, e.g. "restore", needs none
        if (!question || (submitter && submitter.hasAttribute('formaction') && !submitter.dataset.confirm)) {
            return;
        }
        if (typeof bootstrap === 'undefined') {
            if (!window.confirm(question)) {
                event.preventDefault();
            }
            return;
        }
        event.preventDefault();
        pending = {form: form, submitter: submitter};
        dialog();
        document.getElementById('confirm-text').textContent = question;
        modal.show();
    });
})();
