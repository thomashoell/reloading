// Trickler page: asks the application every 1.5 seconds what the device says (weight, target, profile, running) and
// shows it; the application asks the device. Stops asking while the page is hidden.
(function () {
    'use strict';
    var card = document.querySelector('[data-trickler]');
    if (!card) {
        return;
    }
    var message = card.querySelector('[data-trickler-message]');
    var values = card.querySelector('[data-trickler-values]');
    var busy = false;

    function set(selector, text) {
        card.querySelectorAll(selector).forEach(function (element) {
            element.textContent = text;
        });
    }

    function show(state) {
        if (!state.reachable) {
            values.hidden = true;
            message.hidden = false;
            message.textContent = state.message || 'Der Trickler ist nicht erreichbar.';
            return;
        }
        message.hidden = true;
        values.hidden = false;
        set('[data-trickler-weight]', state.weight ?? '–');
        set('[data-trickler-target]', state.target);
        set('[data-trickler-unit]', state.unit);
        var unknown = card.querySelector('[data-trickler-unit-unknown]');
        if (unknown) {
            unknown.hidden = state.unitKnown !== false;
        }
        set('[data-trickler-profile]', state.profile);
        var running = card.querySelector('[data-trickler-running]');
        running.textContent = state.running ? 'läuft' : 'steht';
        running.className = 'badge ' + (state.running ? 'text-bg-warning' : 'text-bg-secondary');
    }

    function ask() {
        if (busy || document.hidden) {
            return;
        }
        busy = true;
        fetch(card.dataset.stateUrl, {cache: 'no-store', headers: {'Accept': 'application/json'}})
            .then(function (response) {
                if (!response.ok) {
                    throw new Error(String(response.status));
                }
                return response.json();
            })
            .then(show)
            .catch(function () {
                show({reachable: false, message: 'Das Ladebuch antwortet nicht.'});
            })
            .finally(function () {
                busy = false;
            });
    }

    ask();
    setInterval(ask, 1500);
})();
