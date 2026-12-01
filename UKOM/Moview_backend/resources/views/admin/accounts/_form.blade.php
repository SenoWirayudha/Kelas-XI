@php($isEdit = isset($manager))

<div class="mb-5">
    <label for="username" class="block text-sm font-semibold text-gray-700 mb-2">Nama</label>
    <input type="text" id="username" name="username" required
           value="{{ old('username', $manager->username ?? '') }}"
           class="w-full px-4 py-2.5 border border-gray-300 rounded-lg focus:ring-2 focus:ring-blue-500 focus:outline-none">
</div>

<div class="mb-5">
    <label for="email" class="block text-sm font-semibold text-gray-700 mb-2">Email</label>
    <input type="email" id="email" name="email" required
           value="{{ old('email', $manager->email ?? '') }}"
           class="w-full px-4 py-2.5 border border-gray-300 rounded-lg focus:ring-2 focus:ring-blue-500 focus:outline-none">
</div>

<div class="mb-5">
    <label for="password" class="block text-sm font-semibold text-gray-700 mb-2">
        Password {{ $isEdit ? '(kosongkan bila tidak diubah)' : 'awal' }}
    </label>
    <input type="password" id="password" name="password" {{ $isEdit ? '' : 'required' }}
           autocomplete="new-password" minlength="8" maxlength="64"
           class="w-full px-4 py-2.5 border border-gray-300 rounded-lg focus:ring-2 focus:ring-blue-500 focus:outline-none">

    {{-- Same checklist + submit gating as the app; the rule is enforced server-side too. --}}
    <ul class="mt-2 space-y-1 text-xs" data-password-rules>
        <li data-rule="length" class="flex items-center gap-2 text-gray-400">
            <i class="fas fa-circle text-[5px]"></i>Min. 8 karakter
        </li>
        <li data-rule="letter" class="flex items-center gap-2 text-gray-400">
            <i class="fas fa-circle text-[5px]"></i>Ada huruf
        </li>
        <li data-rule="number" class="flex items-center gap-2 text-gray-400">
            <i class="fas fa-circle text-[5px]"></i>Ada angka
        </li>
        <li data-rule="symbol" class="flex items-center gap-2 text-gray-400">
            <i class="fas fa-circle text-[5px]"></i>Ada simbol (! @ # $ % ^ &amp; *)
        </li>
    </ul>
    <p class="mt-1 text-xs text-gray-500">Password disimpan dalam bentuk hash.</p>
</div>

<script>
(function () {
    var input = document.getElementById('password');
    if (!input || !input.form) return;
    var list = input.parentElement.querySelector('[data-password-rules]');
    if (!list) return;

    var button = input.form.querySelector('button[type="submit"]');
    var optional = !input.hasAttribute('required');
    var items = {
        length: list.querySelector('[data-rule="length"]'),
        letter: list.querySelector('[data-rule="letter"]'),
        number: list.querySelector('[data-rule="number"]'),
        symbol: list.querySelector('[data-rule="symbol"]')
    };

    function state(value) {
        return {
            length: value.length >= 8 && value.length <= 64,
            letter: /[A-Za-zÀ-ɏ]/.test(value),
            number: /[0-9]/.test(value),
            symbol: /[^A-Za-z0-9À-ɏ]/.test(value)
        };
    }

    function paint(item, ok) {
        if (!item) return;
        item.classList.toggle('text-emerald-600', ok);
        item.classList.toggle('text-gray-400', !ok);
        var icon = item.querySelector('i');
        if (!icon) return;
        icon.className = ok
            ? 'fas fa-check text-[10px]'
            : 'fas fa-circle text-[5px]';
    }

    function refresh() {
        var value = input.value;
        var result = state(value);
        paint(items.length, result.length);
        paint(items.letter, result.letter);
        paint(items.number, result.number);
        paint(items.symbol, result.symbol);

        var valid = result.length && result.letter && result.number && result.symbol;
        if (button) button.disabled = value.length === 0 ? !optional : !valid;
    }

    input.addEventListener('input', refresh);
    refresh();
})();
</script>

<div class="mb-6">
    <label for="cinema_id" class="block text-sm font-semibold text-gray-700 mb-2">Bioskop</label>
    <select id="cinema_id" name="cinema_id" required
            class="w-full px-4 py-2.5 border border-gray-300 rounded-lg focus:ring-2 focus:ring-blue-500 focus:outline-none">
        <option value="">-- Pilih bioskop --</option>
        @foreach($cinemas as $cinema)
        <option value="{{ $cinema->id }}"
                @selected((string) old('cinema_id', $manager->cinema_id ?? '') === (string) $cinema->id)>
            {{ $cinema->cinema_name }}{{ $cinema->city ? ' - ' . $cinema->city : '' }}
        </option>
        @endforeach
    </select>
</div>
