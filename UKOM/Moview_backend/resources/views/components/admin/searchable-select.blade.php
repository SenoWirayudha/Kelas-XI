@props([
    'name' => 'value',
    'options' => [],
    'selected' => '',
    'placeholder' => 'Cari...',
    'valueKey' => 'id',
    'labelKey' => 'label',
    'emptyText' => 'Tidak ada hasil',
    'form' => null,
    'autosubmit' => false,
    'sort' => true,
    'searchable' => true,
])

@php
    // Accept either a collection of models/DTOs or a ready-made array.
    $optionData = collect($options)->map(function ($o) use ($valueKey, $labelKey) {
        $value = is_array($o) ? ($o[$valueKey] ?? null) : data_get($o, $valueKey);
        $label = is_array($o) ? ($o[$labelKey] ?? '') : data_get($o, $labelKey);

        $color = is_array($o) ? ($o['color'] ?? null) : data_get($o, 'color');

        return ['value' => (string) $value, 'label' => (string) $label, 'color' => (string) ($color ?? '')];
    });

    if ($sort) {
        $optionData = $optionData->sortBy('label');
    }

    $optionData = $optionData->values()->all();
@endphp

<div x-data="moviewSingleSelect({
        options: {{ \Illuminate\Support\Js::from($optionData) }},
        selected: {{ \Illuminate\Support\Js::from((string) $selected) }},
        placeholder: {{ \Illuminate\Support\Js::from($placeholder) }},
        emptyText: {{ \Illuminate\Support\Js::from($emptyText) }},
        searchable: {{ \Illuminate\Support\Js::from((bool) $searchable) }}
     })"
     class="relative">
    <input type="hidden" name="{{ $name }}" :value="selected" x-ref="hidden"
           @if($form) form="{{ $form }}" @endif
           @if($autosubmit) onchange="if (this.form) { this.form.submit(); }" @endif>

    <button type="button" x-ref="trigger"
            @click="toggle()"
            class="w-full px-3 py-2 border border-gray-300 rounded-lg bg-white text-sm text-left flex items-center justify-between focus:outline-none focus:ring-2 focus:ring-blue-500">
        <span class="flex min-w-0 items-center gap-2">
            <span x-show="selectedColor()" class="h-2 w-2 flex-shrink-0 rounded-full"
                  :class="selectedColor()"></span>
            <span class="truncate" :class="selectedLabel() ? 'text-gray-800' : 'text-gray-400'"
                  x-text="selectedLabel() || placeholder"></span>
        </span>
        <i class="fas fa-chevron-down text-gray-400 text-xs transition-transform" :class="open ? 'rotate-180' : ''"></i>
    </button>

    {{-- Rendered on <body> with fixed positioning so table/modal containers never clip it.
         x-teleport must live on a <template> (Alpine clones its content). --}}
    <template x-teleport="body">
        <div x-show="open" x-cloak x-ref="menu" x-transition.opacity.duration.100ms
             :style="menuStyle" @click.outside="closeIfOutside($event)"
             class="z-[9999] overflow-hidden rounded-lg border border-gray-300 bg-white shadow-lg">
            @if($searchable)
                <div class="relative border-b border-gray-200 bg-gray-50 p-2">
                    <i class="fas fa-search absolute left-4 top-1/2 -translate-y-1/2 text-sm text-gray-400"></i>
                    <input type="text" x-ref="search" x-model="query"
                           class="w-full rounded border border-gray-300 py-1.5 pl-8 pr-2 text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
                           placeholder="Cari...">
                </div>
            @endif
            <div class="max-h-56 overflow-y-auto p-1">
                <template x-for="option in filtered()" :key="option.value">
                    <button type="button" @click="select(option.value)"
                            class="w-full flex items-center px-3 py-1.5 rounded hover:bg-blue-50 text-sm text-left"
                            :class="selected === option.value ? 'bg-blue-50 text-blue-700' : 'text-gray-700'">
                        <span x-show="option.color" class="mr-2 h-2 w-2 flex-shrink-0 rounded-full"
                              :class="option.color"></span>
                        <span x-text="option.label" class="truncate"></span>
                    </button>
                </template>
                <p x-show="filtered().length === 0" class="text-sm text-gray-400 text-center py-2" x-text="emptyText"></p>
            </div>
        </div>
    </template>
</div>

@once
@push('scripts')
<script>
function moviewSingleSelect(cfg) {
    return {
        options: cfg.options || [],
        selected: cfg.selected || '',
        placeholder: cfg.placeholder || '',
        emptyText: cfg.emptyText || 'Tidak ada hasil',
        searchable: cfg.searchable !== false,
        open: false,
        query: '',
        menuStyle: '',
        _onScroll: null,
        _onResize: null,

        selectedLabel() {
            const found = this.options.find(o => o.value === this.selected);
            return found ? found.label : '';
        },
        selectedColor() {
            const found = this.options.find(o => o.value === this.selected);
            return found ? (found.color || '') : '';
        },
        filtered() {
            const q = (this.query || '').trim().toLowerCase();
            if (!q) return this.options;
            return this.options.filter(o => o.label.toLowerCase().includes(q));
        },
        toggle() {
            this.open ? this.closeMenu() : this.openMenu();
        },
        openMenu() {
            this.open = true;
            this.$nextTick(() => {
                this.positionMenu();
                if (this.searchable) this.$refs.search?.focus();
                // The menu is fixed on <body>: keep it glued to the trigger while the page scrolls.
                this._onScroll = () => this.positionMenu();
                this._onResize = () => this.positionMenu();
                window.addEventListener('scroll', this._onScroll, true);
                window.addEventListener('resize', this._onResize);
            });
        },
        closeMenu() {
            this.open = false;
            this.query = '';
            if (this._onScroll) window.removeEventListener('scroll', this._onScroll, true);
            if (this._onResize) window.removeEventListener('resize', this._onResize);
            this._onScroll = this._onResize = null;
        },
        closeIfOutside(event) {
            if (this.$refs.trigger?.contains(event.target)) return;
            this.closeMenu();
        },
        positionMenu() {
            const trigger = this.$refs.trigger;
            const menu = this.$refs.menu;
            if (!this.open || !trigger || !menu) return;

            const rect = trigger.getBoundingClientRect();
            const menuHeight = menu.offsetHeight || 200;
            const spaceBelow = window.innerHeight - rect.bottom;
            const openUp = spaceBelow < menuHeight + 8 && rect.top > spaceBelow;

            let style = 'position:fixed;left:' + rect.left + 'px;width:' + rect.width + 'px;z-index:9999;';
            style += openUp
                ? 'bottom:' + (window.innerHeight - rect.top + 4) + 'px;'
                : 'top:' + (rect.bottom + 4) + 'px;';
            this.menuStyle = style;
        },
        select(value) {
            this.selected = value;
            this.closeMenu();
            // Let the hidden input announce the change (used by auto-submitting filters).
            this.$nextTick(() => {
                this.$refs.hidden?.dispatchEvent(new Event('change', { bubbles: true }));
            });
        },
    };
}
</script>
@endpush
@endonce
