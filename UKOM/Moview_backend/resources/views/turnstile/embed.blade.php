<!DOCTYPE html>
<html lang="id">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
    <title>Verifikasi Keamanan</title>
    <style>
        html, body {
            margin: 0;
            padding: 0;
            background: transparent;
            overflow: hidden;
        }
        body {
            display: flex;
            align-items: center;
            justify-content: center;
            min-height: 70px;
            color-scheme: dark;
        }
        #turnstile-widget { display: flex; justify-content: center; }
    </style>
</head>
<body>
    <div id="turnstile-widget"></div>

    <script>
    (function () {
        var siteKey = @json($siteKey);
        var bridge = window.TurnstileBridge;

        function send(token) {
            if (bridge && typeof bridge.onToken === 'function') {
                bridge.onToken(token || '');
            }
        }

        if (bridge && typeof bridge.onReady === 'function') {
            bridge.onReady(!!siteKey);
        }

        function fail(reason) {
            if (bridge && typeof bridge.onError === 'function') {
                bridge.onError(reason || 'widget');
            }
            send('');
        }

        window.onTurnstileLoad = function () {
            if (!siteKey || !window.turnstile) {
                send('');
                return;
            }

            window.turnstile.render('#turnstile-widget', {
                sitekey: siteKey,
                theme: 'dark',
                callback: function (token) { send(token); },
                'expired-callback': function () { send(''); },
                'error-callback': function (code) { fail(code || 'widget'); }
            });
        };
    })();
    </script>
    <script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=onTurnstileLoad" async defer></script>
</body>
</html>
