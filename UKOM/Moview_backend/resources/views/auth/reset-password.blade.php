<!DOCTYPE html>
<html lang="id">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Reset Password - Moview</title>
    <link rel="stylesheet" href="{{ asset('css/moview-theme.css') }}">
    <style>
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
            min-height: 100vh;
            display: flex;
            align-items: center;
            justify-content: center;
            background-color: var(--mv-background);
            font-family: 'Inter', ui-sans-serif, system-ui, -apple-system, 'Segoe UI', sans-serif;
            padding: 24px 16px;
        }
        .card {
            width: 100%;
            max-width: 420px;
            background-color: var(--mv-card);
            border: 1px solid var(--mv-border);
            border-radius: 24px;
            padding: 36px 28px;
        }
        h1 { color: var(--mv-text); font-size: 22px; text-align: center; }
        .subtitle { color: var(--mv-text-secondary); font-size: 14px; text-align: center; margin-top: 8px; line-height: 1.6; }
        label { display: block; color: var(--mv-text-secondary); font-size: 13px; margin: 20px 0 6px 4px; }
        .input-wrap {
            position: relative;
            display: flex;
            align-items: center;
        }
        .input-wrap input {
            width: 100%;
            padding: 14px 44px 14px 16px;
            background-color: var(--mv-input);
            border: 1px solid var(--mv-border);
            border-radius: 14px;
            color: var(--mv-text);
            font-size: 15px;
            outline: none;
        }
        .input-wrap input:focus { border-color: var(--mv-primary); }
        .input-wrap .eye-btn {
            position: absolute;
            right: 12px;
            top: 50%;
            transform: translateY(-50%);
            background: none;
            border: none;
            padding: 4px;
            cursor: pointer;
            color: var(--mv-text-secondary);
            display: flex;
            align-items: center;
            justify-content: center;
            width: auto;
            margin-top: 0;
        }
        .input-wrap .eye-btn:hover { color: var(--mv-text); }
        .input-wrap .eye-btn svg { width: 20px; height: 20px; stroke-width: 1.75; fill: none; stroke: currentColor; }
        .btn-submit {
            width: 100%;
            margin-top: 28px;
            padding: 15px;
            background-color: var(--mv-primary);
            border: none;
            border-radius: 28px;
            color: #fff;
            font-size: 15px;
            font-weight: bold;
            cursor: pointer;
            display: flex;
            align-items: center;
            justify-content: center;
            gap: 10px;
        }
        .btn-submit:disabled { opacity: 0.6; cursor: default; }
        .spinner {
            display: none;
            width: 20px;
            height: 20px;
            border: 2.5px solid rgba(255,255,255,0.3);
            border-top-color: #fff;
            border-radius: 50%;
            animation: spin 0.7s linear infinite;
        }
        @keyframes spin { to { transform: rotate(360deg); } }
        .btn-submit.loading .spinner { display: block; }
        .btn-submit.loading .btn-label { display: none; }
        .message { display: none; margin-top: 20px; padding: 14px 16px; border-radius: 14px; font-size: 14px; line-height: 1.6; }
        .message.error { display: block; background-color: rgba(239, 68, 68, 0.12); color: var(--mv-error); border: 1px solid rgba(244, 67, 54, 0.35); }
        .message.success { display: block; background-color: rgba(34, 197, 94, 0.12); color: var(--mv-success); border: 1px solid rgba(76, 175, 80, 0.35); }
        .pw-rules { list-style: none; margin: 10px 0 0 4px; padding: 0; }
        .pw-rules li { display: flex; align-items: center; gap: 8px; font-size: 12px; color: var(--mv-text-secondary); line-height: 1.9; }
        .pw-rules li.met { color: var(--mv-success); }
        .pw-rules li svg { width: 12px; height: 12px; flex: 0 0 auto; }
    </style>
</head>
<body class="moview-theme">
    <div class="card">
        <img src="{{ asset('logo-moview.png') }}" alt="Moview" style="width: 64px; height: 64px; display: block; margin: 0 auto 16px;">
        <h1>Buat Password Baru</h1>
        <p class="subtitle">Masukkan password baru untuk akun Moview-mu.</p>

        <div id="reset-form">
            <label for="password">Password baru</label>
            <div class="input-wrap">
                <input type="password" id="password" minlength="8" maxlength="64" required autocomplete="new-password">
                <button type="button" class="eye-btn" onclick="togglePw('password', this)" aria-label="Toggle password visibility">
                    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0"/><circle cx="12" cy="12" r="3"/></svg>
                </button>
            </div>

            <label for="password_confirmation">Konfirmasi password</label>
            <div class="input-wrap">
                <input type="password" id="password_confirmation" minlength="8" maxlength="64" required autocomplete="new-password">
                <button type="button" class="eye-btn" onclick="togglePw('password_confirmation', this)" aria-label="Toggle password visibility">
                    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0"/><circle cx="12" cy="12" r="3"/></svg>
                </button>
            </div>

            <ul class="pw-rules" id="pw-rules">
                <li data-rule="length"><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><path d="M20 6 9 17l-5-5"/></svg>Min. 8 karakter</li>
                <li data-rule="letter"><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><path d="M20 6 9 17l-5-5"/></svg>Ada huruf</li>
                <li data-rule="number"><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><path d="M20 6 9 17l-5-5"/></svg>Ada angka</li>
                <li data-rule="symbol"><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><path d="M20 6 9 17l-5-5"/></svg>Ada simbol (! @ # $ % ^ &amp; *)</li>
            </ul>

            <p id="pw-match" class="pw-rules" style="color: var(--mv-error); display: none;">Konfirmasi password belum sama.</p>

            <button type="button" class="btn-submit" id="btn-submit" disabled onclick="submitReset()">
                <span class="btn-label">Simpan Password Baru</span>
                <span class="spinner"></span>
            </button>
        </div>

        <div id="message" class="message"></div>
    </div>

    <script>
        var EYE_OPEN = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0"/><circle cx="12" cy="12" r="3"/></svg>';
        var EYE_CLOSED = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M10.733 5.076a10.744 10.744 0 0 1 11.205 6.575 1 1 0 0 1 0 .696 10.747 10.747 0 0 1-1.444 2.49"/><path d="M14.084 14.158a3 3 0 0 1-4.242-4.242"/><path d="M17.479 17.499a10.75 10.75 0 0 1-15.417-5.151 1 1 0 0 1 0-.696 10.75 10.75 0 0 1 4.446-5.143"/><path d="m2 2 20 20"/></svg>';

        function togglePw(fieldId, btn) {
            var input = document.getElementById(fieldId);
            if (input.type === 'password') {
                input.type = 'text';
                btn.innerHTML = EYE_CLOSED;
            } else {
                input.type = 'password';
                btn.innerHTML = EYE_OPEN;
            }
        }

        // Live checklist + submit gating (the backend rule is authoritative).
        function pwState(value) {
            return {
                length: value.length >= 8 && value.length <= 64,
                letter: /[A-Za-zÀ-ɏ]/.test(value),
                number: /[0-9]/.test(value),
                symbol: /[^A-Za-z0-9À-ɏ]/.test(value)
            };
        }

        function refreshRules() {
            var value = document.getElementById('password').value;
            var confirm = document.getElementById('password_confirmation').value;
            var state = pwState(value);
            var rules = document.getElementById('pw-rules');
            Object.keys(state).forEach(function (key) {
                var item = rules.querySelector('[data-rule="' + key + '"]');
                if (item) item.classList.toggle('met', state[key]);
            });

            var match = document.getElementById('pw-match');
            var matches = confirm.length > 0 && confirm === value;
            match.style.display = (confirm.length > 0 && !matches) ? 'block' : 'none';

            var valid = state.length && state.letter && state.number && state.symbol && matches
                && value === confirm;
            document.getElementById('btn-submit').disabled = !valid;
        }

        document.getElementById('password').addEventListener('input', refreshRules);
        document.getElementById('password_confirmation').addEventListener('input', refreshRules);
        refreshRules();

        function submitReset() {
            var rulesOk = pwState(document.getElementById('password').value);
            var value = document.getElementById('password').value;
            if (!(rulesOk.length && rulesOk.letter && rulesOk.number && rulesOk.symbol)
                || value !== document.getElementById('password_confirmation').value) {
                var message = document.getElementById('message');
                message.className = 'message error';
                message.textContent = 'Password minimal 8 karakter dan harus mengandung huruf, angka, dan simbol, serta sama dengan konfirmasi.';
                return;
            }
            var container = document.getElementById('reset-form');
            var button = document.getElementById('btn-submit');
            var message = document.getElementById('message');
            var token = '{{ $token }}';

            message.className = 'message';
            button.classList.add('loading');
            button.disabled = true;

            fetch('/api/v1/reset-password', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
                body: JSON.stringify({
                    token: token,
                    password: document.getElementById('password').value,
                    password_confirmation: document.getElementById('password_confirmation').value
                })
            })
            .then(function (response) {
                return response.json().then(function (data) {
                    return { ok: response.ok, data: data };
                });
            })
            .then(function (result) {
                button.classList.remove('loading');
                refreshRules();
                if (result.ok && result.data.success) {
                    container.style.display = 'none';
                    message.className = 'message success';
                    message.innerHTML = '<strong>Password berhasil diubah!</strong><br>Kembali ke app dan login dengan password barumu.';
                } else {
                    message.className = 'message error';
                    message.textContent = (result.data && result.data.message)
                        ? result.data.message
                        : 'Gagal mengubah password. Coba lagi.';
                }
            })
            .catch(function () {
                button.classList.remove('loading');
                refreshRules();
                message.className = 'message error';
                message.textContent = 'Tidak dapat terhubung ke server. Periksa koneksi lalu coba lagi.';
            });
        }
    </script>
</body>
</html>
