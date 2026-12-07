/*
 * Gateway sign-in for Swagger UI (dev and staging only).
 *
 * Swagger UI's own "Authorize" opens Keycloak in a popup and needs window.opener to get the code back.
 * Some browsers (embedded ones such as the Claude desktop app's browser pane) load the sign-in in the
 * same tab instead, which unloads Swagger UI. This bar signs in through the gateway instead, the same
 * way the web app does: a full-page redirect to Keycloak and back, a session cookie, and the gateway
 * relays the access token to the services. The token never reaches the browser. Swagger UI adds the
 * CSRF header to "Try it out" requests (springdoc swagger-ui.csrf).
 */
(function () {
    'use strict';

    var SIGN_IN = '/swagger-ui/sign-in';

    function cookie(name) {
        var match = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'));
        return match ? decodeURIComponent(match[1]) : null;
    }

    /* Spring Security's BREACH-safe token for form posts: base64url(random || random XOR token). */
    function maskedCsrfToken(token) {
        var bytes = new TextEncoder().encode(token);
        var random = crypto.getRandomValues(new Uint8Array(bytes.length));
        var combined = new Uint8Array(bytes.length * 2);
        combined.set(random);
        for (var i = 0; i < bytes.length; i++) {
            combined[bytes.length + i] = random[i] ^ bytes[i];
        }
        return btoa(String.fromCharCode.apply(null, combined)).replace(/\+/g, '-').replace(/\//g, '_');
    }

    /* A full-page form POST, so the browser follows the redirect to Keycloak and the SSO session ends too. */
    function signOut() {
        var token = cookie('XSRF-TOKEN');
        if (!token) {
            window.location.reload();
            return;
        }
        var form = document.createElement('form');
        form.method = 'post';
        form.action = '/logout';
        var field = document.createElement('input');
        field.type = 'hidden';
        field.name = '_csrf';
        field.value = maskedCsrfToken(token);
        form.appendChild(field);
        document.body.appendChild(form);
        form.submit();
    }

    function signInUrl() {
        var definition = new URLSearchParams(window.location.search).get('urls.primaryName');
        return definition ? SIGN_IN + '?definition=' + encodeURIComponent(definition) : SIGN_IN;
    }

    function element(tag, text, style) {
        var node = document.createElement(tag);
        if (text) {
            node.textContent = text;
        }
        if (style) {
            node.style.cssText = style;
        }
        return node;
    }

    var BUTTON = 'margin-left:12px;padding:4px 14px;border:2px solid #49cc90;border-radius:4px;background:#fff;'
        + 'color:#3b4151;font-weight:700;cursor:pointer;text-decoration:none;font-size:14px;';

    function render(signedIn, username) {
        var bar = document.getElementById('furnistore-session');
        if (!bar) {
            bar = element('div', null, 'font-family:sans-serif;font-size:14px;color:#3b4151;background:#f0f9f4;'
                + 'border-bottom:1px solid #49cc90;padding:8px 20px;display:flex;align-items:center;flex-wrap:wrap;');
            bar.id = 'furnistore-session';
            document.body.insertBefore(bar, document.body.firstChild);
        }
        bar.replaceChildren();
        if (signedIn) {
            bar.appendChild(element('span', 'Signed in through the gateway' + (username ? ' as ' + username : '')
                + '. "Try it out" uses this session; no need to Authorize.'));
            var out = element('button', 'Sign out', BUTTON);
            out.type = 'button';
            out.addEventListener('click', signOut);
            bar.appendChild(out);
        } else {
            bar.appendChild(element('span', 'Not signed in. Sign in through the gateway (works in every browser), '
                + 'or use Authorize below for a bearer token.'));
            var link = element('a', 'Sign in', BUTTON);
            link.href = signInUrl();
            bar.appendChild(link);
        }
    }

    function refresh() {
        fetch('/api/v1/me', {credentials: 'same-origin', headers: {Accept: 'application/json'}})
            .then(function (response) {
                if (response.status === 401) {
                    render(false);
                } else if (response.ok) {
                    return response.json().then(function (me) {
                        render(true, me.username);
                    });
                } else {
                    render(true, null); // signed in, but tenant-service could not describe the caller
                }
            })
            .catch(function () {
                render(false);
            });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', refresh);
    } else {
        refresh();
    }
}());
