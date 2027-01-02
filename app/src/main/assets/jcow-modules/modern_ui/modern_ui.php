<?php
class modern_ui {
    private function csrf() {
        if (empty($_SESSION['pidroid_csrf'])) {
            $_SESSION['pidroid_csrf'] = bin2hex(random_bytes(16));
        }
        return $_SESSION['pidroid_csrf'];
    }

    private function esc($s) {
        return htmlspecialchars((string)$s, ENT_QUOTES, 'UTF-8');
    }

    private function hex($v, $fallback) {
        $v = trim((string)$v);
        return preg_match('/^#[0-9a-fA-F]{6}$/', $v) ? strtolower($v) : $fallback;
    }

    function index() {
        do_auth(3);
        nav('Theme & UI Customizer');
        set_title('Theme, PWA & UI Customizer');
        $csrf = $this->csrf();
        $msg = '';

        if ($_SERVER['REQUEST_METHOD'] === 'POST') {
            if (!hash_equals($csrf, (string)($_POST['csrf'] ?? ''))) {
                $msg = '<div class="alert alert-danger">Security token expired.</div>';
            } else {
                $brand = trim(mb_substr((string)($_POST['mui_brand'] ?? 'Jcow'), 0, 40)) ?: 'Jcow';
                $primary = $this->hex($_POST['mui_primary'] ?? '', '#1877f2');
                $secondary = $this->hex($_POST['mui_secondary'] ?? '', '#6c5ce7');
                $radius = (int)($_POST['mui_radius'] ?? 12);
                if (!in_array($radius, [6, 10, 12, 16, 20], true)) $radius = 12;
                $width = (int)($_POST['mui_width'] ?? 820);
                if (!in_array($width, [680, 820, 1040, 1200], true)) $width = 820;
                $font = (string)($_POST['mui_font'] ?? 'system');
                if (!in_array($font, ['system', 'clean', 'rounded', 'serif'], true)) $font = 'system';
                $mode = (string)($_POST['mui_default_mode'] ?? 'light');
                if (!in_array($mode, ['light', 'dark', 'auto'], true)) $mode = 'light';
                $maxChars = max(140, min(50000, (int)($_POST['miniblog_maximum'] ?? 5000)));
                $ann = trim(mb_substr((string)($_POST['mui_announcement'] ?? ''), 0, 240));
                $footerNote = trim(mb_substr((string)($_POST['mui_footer_note'] ?? ''), 0, 240));
                $customCss = preg_replace('/<\/\s*style/i', '', mb_substr((string)($_POST['mui_custom_css'] ?? ''), 0, 20000));

                set_gvar('site_name', $brand);
                set_gvar('mui_brand', $brand);
                set_gvar('mui_primary', $primary);
                set_gvar('mui_secondary', $secondary);
                set_gvar('mui_radius', (string)$radius);
                set_gvar('mui_width', (string)$width);
                set_gvar('mui_font', $font);
                set_gvar('mui_default_mode', $mode);
                set_gvar('miniblog_maximum', (string)$maxChars);
                set_gvar('mui_show_quicknav', !empty($_POST['mui_show_quicknav']) ? '1' : '0');
                set_gvar('mui_show_animations', !empty($_POST['mui_show_animations']) ? '1' : '0');
                set_gvar('mui_show_pwa', !empty($_POST['mui_show_pwa']) ? '1' : '0');
                set_gvar('mui_show_dark_toggle', !empty($_POST['mui_show_dark_toggle']) ? '1' : '0');
                set_gvar('mui_show_bottom_nav', !empty($_POST['mui_show_bottom_nav']) ? '1' : '0');
                set_gvar('mui_announcement', $ann);
                set_gvar('mui_footer_note', $footerNote);
                set_gvar('mui_custom_css', $customCss);

                // Keep PWA manifest synced live with chosen brand & theme color
                $manifest = [
                    'name' => $brand,
                    'short_name' => mb_substr($brand, 0, 12),
                    'start_url' => '/',
                    'scope' => '/',
                    'display' => 'standalone',
                    'background_color' => ($mode === 'dark') ? '#18191a' : '#f0f2f5',
                    'theme_color' => $primary,
                    'icons' => [
                        ['src' => '/custom/pwa-icon.svg', 'sizes' => 'any', 'type' => 'image/svg+xml', 'purpose' => 'any maskable'],
                    ],
                ];
                @file_put_contents('/opt/jcow/custom/manifest.webmanifest', json_encode($manifest, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES));
                $initial = htmlspecialchars(mb_strtoupper(mb_substr($brand, 0, 1)) ?: 'C', ENT_QUOTES, 'UTF-8');
                $pwaSvg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">'
                    . '<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">'
                    . '<stop offset="0" stop-color="' . $primary . '"/><stop offset="1" stop-color="' . $secondary . '"/>'
                    . '</linearGradient></defs>'
                    . '<rect width="512" height="512" rx="112" fill="url(#g)"/>'
                    . '<text x="256" y="340" text-anchor="middle" fill="#fff" font-family="system-ui,Segoe UI,Roboto,sans-serif" font-size="270" font-weight="800">' . $initial . '</text>'
                    . '</svg>';
                @file_put_contents('/opt/jcow/custom/pwa-icon.svg', $pwaSvg);
                $logoSvg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 220 48">'
                    . '<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">'
                    . '<stop offset="0" stop-color="' . $primary . '"/><stop offset="1" stop-color="' . $secondary . '"/>'
                    . '</linearGradient></defs>'
                    . '<circle cx="24" cy="24" r="21" fill="url(#g)"/>'
                    . '<text x="24" y="32" text-anchor="middle" fill="#fff" font-family="system-ui,Segoe UI,Roboto,sans-serif" font-size="24" font-weight="800">' . $initial . '</text>'
                    . '<text x="56" y="32" fill="' . $primary . '" font-family="system-ui,Segoe UI,Roboto,sans-serif" font-size="24" font-weight="800">' . $this->esc(mb_substr($brand, 0, 14)) . '</text>'
                    . '</svg>';
                @file_put_contents('/opt/jcow/custom/brand-logo.svg', $logoSvg);
                $msg = '<div class="alert alert-success">All customization settings, brand logo, and PWA manifest saved!</div>';
            }
        }

        $brand = (string)(get_gvar('mui_brand') ?: get_gvar('site_name') ?: 'Jcow');
        $primary = $this->hex(get_gvar('mui_primary'), '#1877f2');
        $secondary = $this->hex(get_gvar('mui_secondary'), '#6c5ce7');
        $radius = (int)(get_gvar('mui_radius') ?: 12);
        $width = (int)(get_gvar('mui_width') ?: 820);
        $font = (string)(get_gvar('mui_font') ?: 'system');
        $mode = (string)(get_gvar('mui_default_mode') ?: 'light');
        $maxChars = (int)(get_gvar('miniblog_maximum') ?: 5000);
        $ann = (string)(get_gvar('mui_announcement') ?: '');
        $footerNote = (string)(get_gvar('mui_footer_note') ?: '');
        $customCss = (string)(get_gvar('mui_custom_css') ?: '');
        $chk = fn($k) => get_gvar($k) !== '0' ? 'checked' : '';
        $sel = fn($cur, $v) => (string)$cur === (string)$v ? 'selected' : '';

        $presets = [
            ['Facebook Blue', '#1877f2', '#42a5f5'],
            ['Indigo', '#4f46e5', '#7c3aed'],
            ['Emerald', '#059669', '#10b981'],
            ['Rose', '#e11d48', '#f97316'],
            ['Amber', '#d97706', '#f59e0b'],
            ['Slate', '#0f172a', '#475569'],
        ];
        $presetBtns = '';
        foreach ($presets as [$lbl, $p1, $p2]) {
            $presetBtns .= '<button type="button" class="btn btn-xs btn-default" style="margin:2px;" onclick="document.getElementById(\'mui_p\').value=\'' . $p1 . '\';document.getElementById(\'mui_s\').value=\'' . $p2 . '\';">'
                . '<span style="display:inline-block;width:10px;height:10px;border-radius:50%;background:' . $p1 . ';margin-right:4px;"></span>' . $this->esc($lbl) . '</button>';
        }

        c($msg . '<div class="pidroid-card">'
            . '<h3 style="margin-top:0;"><i class="fa fa-paint-brush"></i> Live Theme, PWA &amp; UI Customizer</h3>'
            . '<p class="sub">Customize colors, typography, layout, animations, announcements, PWA branding, and custom CSS across your entire social network.</p>'
            . '<form method="post" action="' . url('modern_ui') . '" style="display:flex;flex-direction:column;gap:12px;">'
            . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
            . '<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:12px;">'
            . '<label>Brand / App Name (PWA &amp; Title)<input type="text" name="mui_brand" value="' . $this->esc($brand) . '" class="form-control" /></label>'
            . '<label>Primary Color <input type="color" id="mui_p" name="mui_primary" value="' . $primary . '" style="height:36px;width:100%;border-radius:8px;border:1px solid #ccc;" /></label>'
            . '<label>Secondary Accent Color <input type="color" id="mui_s" name="mui_secondary" value="' . $secondary . '" style="height:36px;width:100%;border-radius:8px;border:1px solid #ccc;" /></label>'
            . '</div>'
            . '<div><strong>One-click palettes:</strong> ' . $presetBtns . '</div>'
            . '<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(180px,1fr));gap:12px;">'
            . '<label>Default Mode<select name="mui_default_mode" class="form-control"><option value="light" ' . $sel($mode, 'light') . '>Light</option><option value="dark" ' . $sel($mode, 'dark') . '>Dark</option><option value="auto" ' . $sel($mode, 'auto') . '>Auto (device)</option></select></label>'
            . '<label>Card Corners<select name="mui_radius" class="form-control"><option value="6" ' . $sel($radius, 6) . '>Crisp (6px)</option><option value="10" ' . $sel($radius, 10) . '>Clean (10px)</option><option value="12" ' . $sel($radius, 12) . '>Modern (12px)</option><option value="16" ' . $sel($radius, 16) . '>Soft (16px)</option><option value="20" ' . $sel($radius, 20) . '>Pill (20px)</option></select></label>'
            . '<label>Feed Width<select name="mui_width" class="form-control"><option value="680" ' . $sel($width, 680) . '>Compact (680px)</option><option value="820" ' . $sel($width, 820) . '>Standard (820px)</option><option value="1040" ' . $sel($width, 1040) . '>Wide (1040px)</option><option value="1200" ' . $sel($width, 1200) . '>Extra Wide (1200px)</option></select></label>'
            . '<label>Font Style<select name="mui_font" class="form-control"><option value="system" ' . $sel($font, 'system') . '>System UI</option><option value="clean" ' . $sel($font, 'clean') . '>Clean Sans</option><option value="rounded" ' . $sel($font, 'rounded') . '>Rounded</option><option value="serif" ' . $sel($font, 'serif') . '>Classic Serif</option></select></label>'
            . '<label>Max Status Length<input type="number" name="miniblog_maximum" min="140" max="50000" value="' . $maxChars . '" class="form-control" /></label>'
            . '</div>'
            . '<div style="display:flex;flex-wrap:wrap;gap:14px;padding:8px 0;">'
            . '<label style="font-weight:normal;"><input type="checkbox" name="mui_show_quicknav" value="1" ' . $chk('mui_show_quicknav') . ' /> Quick Nav Bar</label>'
            . '<label style="font-weight:normal;"><input type="checkbox" name="mui_show_animations" value="1" ' . $chk('mui_show_animations') . ' /> Animated Icons &amp; Transitions</label>'
            . '<label style="font-weight:normal;"><input type="checkbox" name="mui_show_pwa" value="1" ' . $chk('mui_show_pwa') . ' /> PWA Install Support</label>'
            . '<label style="font-weight:normal;"><input type="checkbox" name="mui_show_dark_toggle" value="1" ' . $chk('mui_show_dark_toggle') . ' /> Dark Mode Button</label>'
            . '<label style="font-weight:normal;"><input type="checkbox" name="mui_show_bottom_nav" value="1" ' . $chk('mui_show_bottom_nav') . ' /> Mobile Bottom Tab Bar</label>'
            . '</div>'
            . '<label>Announcement Banner (optional, shown above feed)<input type="text" name="mui_announcement" value="' . $this->esc($ann) . '" placeholder="Welcome to our community!" class="form-control" /></label>'
            . '<label>Custom Footer Note (optional, keeps Powered by Jcow attribution)<input type="text" name="mui_footer_note" value="' . $this->esc($footerNote) . '" placeholder="Hosted privately on our community server" class="form-control" /></label>'
            . '<label>Custom CSS (advanced overrides)<textarea name="mui_custom_css" rows="6" spellcheck="false" style="font-family:monospace;" class="form-control" placeholder="/* Example: .story { border-width: 2px; } */">' . $this->esc($customCss) . '</textarea></label>'
            . '<div style="display:flex;gap:8px;flex-wrap:wrap;">'
            . '<button type="submit" class="btn btn-primary btn-sm"><i class="fa fa-save"></i> Save &amp; Apply Live</button>'
            . '<a href="' . url('admin/plugins') . '" class="btn btn-default btn-sm"><i class="fa fa-puzzle-piece"></i> Manage Modules &amp; Themes</a>'
            . '<a href="' . url('admin/files') . '" class="btn btn-default btn-sm"><i class="fa fa-code"></i> Edit Files</a>'
            . '</div></form></div>');
        section_close('Theme, PWA & UI Customizer');
    }
}
