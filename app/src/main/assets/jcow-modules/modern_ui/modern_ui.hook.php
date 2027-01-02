<?php
function modern_ui_menu() {
    return [];
}

function modern_ui_hex($val, $fallback) {
    $v = trim((string)$val);
    return preg_match('/^#[0-9a-fA-F]{6}$/', $v) ? strtolower($v) : $fallback;
}

function modern_ui_opts() {
    $radius = (int)(get_gvar('mui_radius') ?: 12);
    if (!in_array($radius, [6, 10, 12, 16, 20], true)) $radius = 12;
    $width = (int)(get_gvar('mui_width') ?: 820);
    if (!in_array($width, [680, 820, 1040, 1200], true)) $width = 820;
    $fontKey = (string)(get_gvar('mui_font') ?: 'system');
    $fonts = [
        'system' => '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif',
        'clean' => '"Inter", -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif',
        'rounded' => 'ui-rounded, "SF Pro Rounded", "Segoe UI", "Trebuchet MS", sans-serif',
        'serif' => 'Georgia, "Times New Roman", serif',
    ];
    $mode = (string)(get_gvar('mui_default_mode') ?: 'light');
    if (!in_array($mode, ['light', 'dark', 'auto'], true)) $mode = 'light';
    return [
        'brand' => (string)(get_gvar('mui_brand') ?: get_gvar('site_name') ?: 'Community'),
        'slogan' => (string)(get_gvar('site_slogan') ?: 'Connect with friends and share moments with your community.'),
        'primary' => modern_ui_hex(get_gvar('mui_primary'), '#1877f2'),
        'secondary' => modern_ui_hex(get_gvar('mui_secondary'), '#42a5f5'),
        'radius' => $radius,
        'width' => $width,
        'font_key' => isset($fonts[$fontKey]) ? $fontKey : 'system',
        'font_css' => $fonts[$fontKey] ?? $fonts['system'],
        'mode' => $mode,
        'show_quicknav' => get_gvar('mui_show_quicknav') !== '0',
        'show_animations' => get_gvar('mui_show_animations') !== '0',
        'show_pwa' => get_gvar('mui_show_pwa') !== '0',
        'show_dark_toggle' => get_gvar('mui_show_dark_toggle') !== '0',
        'show_bottom_nav' => get_gvar('mui_show_bottom_nav') !== '0',
        'announcement' => trim((string)(get_gvar('mui_announcement') ?: '')),
        'footer_note' => trim((string)(get_gvar('mui_footer_note') ?: '')),
        'custom_css' => (string)(get_gvar('mui_custom_css') ?: ''),
    ];
}

function modern_ui_header() {
    global $client, $application;
    $o = modern_ui_opts();
    $home = function_exists('uhome') ? uhome() : '';
    $base = function_exists('ubase') ? ubase() : ($home . '/index.php?p=');
    $brandEsc = htmlspecialchars($o['brand'], ENT_QUOTES, 'UTF-8');
    $primary = $o['primary'];
    $secondary = $o['secondary'];
    $radius = $o['radius'];
    $width = $o['width'];
    $fontCss = $o['font_css'];
    $customCss = preg_replace('/<\/\s*style/i', '', $o['custom_css']);
    $isLoggedIn = !empty($client['id']);
    $appName = strtolower((string)($application ?? ''));
    $customLogo = (string)(get_gvar('custom_logo') ?: '');
    $customLogoUrl = $customLogo && function_exists('media_path') ? media_path($customLogo) : '';

    $cfg = json_encode([
        'base' => $base,
        'home' => $home,
        'brand' => $o['brand'],
        'slogan' => $o['slogan'],
        'primary' => $primary,
        'secondary' => $secondary,
        'mode' => $o['mode'],
        'loggedIn' => $isLoggedIn,
        'app' => $appName,
        'customLogo' => $customLogoUrl,
        'showQuicknav' => $o['show_quicknav'],
        'showAnimations' => $o['show_animations'],
        'showPwa' => $o['show_pwa'],
        'showDarkToggle' => $o['show_dark_toggle'],
        'showBottomNav' => $o['show_bottom_nav'],
        'announcement' => $o['announcement'],
        'footerNote' => $o['footer_note'],
        'links' => [
            'home' => $home ?: '/',
            'feed' => $base . 'feed',
            'login' => $base . 'member/login',
            'signup' => $base . 'member/signup',
            'chpass' => $base . 'member/chpass',
            'friends' => $base . 'friends',
            'stories24' => $base . 'stories24',
            'reels' => $base . 'reels',
            'photos' => $base . 'photos',
            'groups_hub' => $base . 'groups_hub',
            'events' => $base . 'groups_hub/events',
            'polls' => $base . 'polls',
            'marketplace' => $base . 'marketplace',
            'saved' => $base . 'saved',
            'customize' => $base . 'modern_ui',
        ],
    ], JSON_HEX_TAG | JSON_HEX_APOS | JSON_HEX_QUOT);

    $pwaTags = '';
    if ($o['show_pwa']) {
        $pwaTags = '<link rel="manifest" href="' . htmlspecialchars($home, ENT_QUOTES, 'UTF-8') . '/manifest.webmanifest" />' . "\n"
            . '<meta name="theme-color" content="' . $primary . '" />' . "\n"
            . '<meta name="apple-mobile-web-app-capable" content="yes" />' . "\n"
            . '<meta name="apple-mobile-web-app-status-bar-style" content="default" />' . "\n"
            . '<meta name="apple-mobile-web-app-title" content="' . $brandEsc . '" />' . "\n"
            . '<link rel="apple-touch-icon" href="' . htmlspecialchars($home, ENT_QUOTES, 'UTF-8') . '/custom/pwa-icon.svg" />' . "\n";
    }

    return $pwaTags . <<<HTML
<style id="pidroid-modern-ui">
:root {
  --fb-bg: #f0f2f5;
  --fb-surface: #ffffff;
  --fb-surface-2: #f0f2f5;
  --fb-surface-hover: #e4e6eb;
  --fb-border: #e4e6eb;
  --fb-divider: #dadde1;
  --fb-text: #050505;
  --fb-muted: #65676b;
  --fb-primary: {$primary};
  --fb-secondary: {$secondary};
  --fb-green: #42b72a;
  --fb-green-hover: #36a420;
  --fb-primary-soft: color-mix(in srgb, {$primary} 12%, transparent);
  --fb-radius: {$radius}px;
  --fb-max-w: {$width}px;
  --fb-nav-h: 56px;
  --fb-shadow: 0 1px 2px rgba(0, 0, 0, 0.10), 0 0 1px rgba(0, 0, 0, 0.06);
  --fb-shadow-md: 0 2px 12px rgba(0, 0, 0, 0.12);
  --fb-shadow-lg: 0 12px 32px rgba(0, 0, 0, 0.16);
}
html.pidroid-dark {
  --fb-bg: #18191a;
  --fb-surface: #242526;
  --fb-surface-2: #3a3b3c;
  --fb-surface-hover: #4e4f50;
  --fb-border: #3e4042;
  --fb-divider: #3e4042;
  --fb-text: #e4e6eb;
  --fb-muted: #b0b3b8;
  --fb-primary-soft: color-mix(in srgb, {$primary} 24%, transparent);
  --fb-shadow: 0 1px 4px rgba(0, 0, 0, 0.45);
  --fb-shadow-md: 0 4px 16px rgba(0, 0, 0, 0.5);
  --fb-shadow-lg: 0 12px 36px rgba(0, 0, 0, 0.6);
}

*, *::before, *::after { box-sizing: border-box; }
html, body {
  max-width: 100%;
  overflow-x: clip;
  margin: 0;
}
body {
  font-family: {$fontCss} !important;
  background: var(--fb-bg) !important;
  color: var(--fb-text) !important;
  line-height: 1.46;
  padding-top: var(--fb-nav-h) !important;
  transition: background-color 0.2s ease, color 0.2s ease;
  -webkit-font-smoothing: antialiased;
}
body.pidroid-auth-page {
  padding-top: 0 !important;
  background: var(--fb-bg) !important;
}
body.pidroid-auth-page #jcow_primary_menubar_box,
body.pidroid-auth-page #jcow_app_menu,
body.pidroid-auth-page #jcow_top_menu_box,
body.pidroid-auth-page #topbar_box,
body.pidroid-auth-page #nav,
body.pidroid-auth-page #pidroid-quicknav,
body.pidroid-auth-page #pidroid-bottom-nav,
body.pidroid-auth-page #jcow_main_box > div[style*="width:190px"] {
  display: none !important;
}
body.pidroid-auth-page #jcow_main_box {
  display: block !important;
  max-width: 1020px !important;
  padding: 28px 16px 36px !important;
  margin: 0 auto !important;
}
body.pidroid-auth-page #jcow_main {
  width: 100% !important;
  max-width: 100% !important;
  padding: 0 !important;
}
body.pidroid-auth-page #jcow_content,
body.pidroid-auth-page .section_content,
body.pidroid-auth-page .block {
  background: transparent !important;
  border: none !important;
  box-shadow: none !important;
  padding: 0 !important;
}

/* ====== Top Navbar (Facebook 56px Frosted Header) ====== */
#jcow_primary_menubar_box {
  position: fixed !important;
  top: 0 !important;
  left: 0 !important;
  right: 0 !important;
  height: var(--fb-nav-h) !important;
  width: 100% !important;
  background: color-mix(in srgb, var(--fb-surface) 95%, transparent) !important;
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  box-shadow: 0 1px 8px rgba(0, 0, 0, 0.08) !important;
  border-bottom: 1px solid var(--fb-border) !important;
  z-index: 500 !important;
}
#jcow_primary_menubar {
  max-width: 1440px !important;
  width: 100% !important;
  height: var(--fb-nav-h) !important;
  margin: 0 auto !important;
  padding: 0 12px !important;
  display: flex !important;
  align-items: center !important;
  justify-content: space-between !important;
  gap: 8px !important;
}
#jcow_top_left {
  display: flex !important;
  align-items: center !important;
  gap: 8px !important;
  flex: 0 0 auto !important;
  min-width: 0;
}
#jcow_primary_logo a.pidroid-brand-link {
  display: inline-flex !important;
  align-items: center !important;
  gap: 8px !important;
  text-decoration: none !important;
  color: var(--fb-primary) !important;
  font-weight: 800 !important;
  font-size: 20px !important;
  letter-spacing: -0.4px;
  line-height: 1;
}
.pidroid-brand-mark {
  width: 38px;
  height: 38px;
  flex: 0 0 38px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, var(--fb-primary), var(--fb-secondary));
  color: #fff;
  font-weight: 900;
  font-size: 21px;
  box-shadow: 0 2px 8px color-mix(in srgb, var(--fb-primary) 38%, transparent);
}
.pidroid-brand-word {
  color: var(--fb-primary);
  white-space: nowrap;
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
}
#jcow_sec_menu {
  padding: 0 !important;
}
#jcow_sec_menu a {
  width: 38px !important;
  height: 38px !important;
  border-radius: 50% !important;
  background: var(--fb-surface-2) !important;
  color: var(--fb-text) !important;
  display: inline-flex !important;
  align-items: center !important;
  justify-content: center !important;
  font-size: 17px !important;
  text-decoration: none !important;
}
#jcow_sec_menu a:hover { background: var(--fb-surface-hover) !important; }

/* Center Search Bar (overrides legacy inline width:400px) */
#jcow_primary_menu {
  flex: 1 1 320px !important;
  max-width: 440px !important;
  min-width: 0 !important;
  margin: 0 8px !important;
  overflow: visible !important;
}
#jcow_primary_menu > div {
  width: 100% !important;
  max-width: 440px !important;
  position: relative !important;
}
#jcow_primary_menu form {
  display: flex !important;
  align-items: center !important;
  position: relative !important;
  width: 100% !important;
  margin: 0 !important;
}
#search_box {
  width: 100% !important;
  height: 38px !important;
  border-radius: 999px !important;
  padding: 0 42px 0 16px !important;
  margin: 0 !important;
  background: var(--fb-surface-2) !important;
  color: var(--fb-text) !important;
  border: 1px solid transparent !important;
  font-size: 14.5px !important;
}
#search_box:focus {
  border-color: var(--fb-primary) !important;
  background: var(--fb-surface) !important;
  box-shadow: 0 0 0 3px var(--fb-primary-soft) !important;
}
#search_btn {
  position: absolute !important;
  right: 4px !important;
  top: 50% !important;
  transform: translateY(-50%) !important;
  width: 30px !important;
  height: 30px !important;
  border-radius: 50% !important;
  border: none !important;
  background: transparent !important;
  color: var(--fb-muted) !important;
  display: inline-flex !important;
  align-items: center !important;
  justify-content: center !important;
  cursor: pointer !important;
}
#search_btn:hover { background: var(--fb-surface-hover) !important; color: var(--fb-primary) !important; }

/* Right Action Icons */
#jcow_user_panel {
  width: auto !important;
  flex: 0 0 auto !important;
  display: flex !important;
  align-items: center !important;
  justify-content: flex-end !important;
  gap: 6px !important;
  padding: 0 !important;
  color: var(--fb-text) !important;
}
#jcow_user_panel .top_icon {
  position: relative !important;
  width: 38px !important;
  height: 38px !important;
  border-radius: 50% !important;
  background: var(--fb-surface-2) !important;
  color: var(--fb-text) !important;
  display: inline-flex !important;
  align-items: center !important;
  justify-content: center !important;
  text-decoration: none !important;
  font-size: 16px !important;
  transition: background 0.15s ease, color 0.15s ease, transform 0.12s ease;
}
#jcow_user_panel .top_icon:hover {
  background: var(--fb-primary-soft) !important;
  color: var(--fb-primary) !important;
}
#jcow_user_panel .dropdown > a > span {
  background: var(--fb-surface-2) !important;
  padding: 2px !important;
  border-radius: 50% !important;
  display: inline-flex !important;
  align-items: center !important;
  justify-content: center !important;
}
#jcow_user_panel .dropdown > a img {
  width: 34px !important;
  height: 34px !important;
  border-radius: 50% !important;
  object-fit: cover !important;
  display: block;
}
#jcow_user_panel .dropdown-menu {
  background: var(--fb-surface) !important;
  border: 1px solid var(--fb-border) !important;
  border-radius: var(--fb-radius) !important;
  box-shadow: var(--fb-shadow-lg) !important;
  padding: 8px !important;
  min-width: 210px !important;
}
#jcow_user_panel .dropdown-menu a {
  color: var(--fb-text) !important;
  border-radius: 8px !important;
  padding: 9px 12px !important;
  font-weight: 500 !important;
  text-decoration: none !important;
}
#jcow_user_panel .dropdown-menu a:hover {
  background: var(--fb-surface-2) !important;
}
.pidroid-nav-auth-btns {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
.pidroid-nav-login {
  padding: 7px 14px !important;
  border-radius: 8px !important;
  font-weight: 600 !important;
  font-size: 13.5px !important;
  background: var(--fb-surface-2) !important;
  color: var(--fb-text) !important;
  text-decoration: none !important;
}
.pidroid-nav-signup {
  padding: 7px 14px !important;
  border-radius: 8px !important;
  font-weight: 600 !important;
  font-size: 13.5px !important;
  background: var(--fb-primary) !important;
  color: #fff !important;
  text-decoration: none !important;
}

/* ====== Main 3-Column Facebook Grid ====== */
#jcow_main_box {
  max-width: calc(var(--fb-max-w) + 520px) !important;
  width: 100% !important;
  margin: 0 auto !important;
  padding: 16px 12px 48px !important;
  display: flex !important;
  flex-wrap: nowrap !important;
  align-items: flex-start !important;
  gap: 16px !important;
  overflow: visible !important;
}
#jcow_main_box > div[style*="width:190px"] {
  display: none !important;
}
#jcow_app_menu {
  position: sticky !important;
  top: calc(var(--fb-nav-h) + 12px) !important;
  flex: 0 0 240px !important;
  width: 240px !important;
  max-height: calc(100vh - var(--fb-nav-h) - 24px);
  overflow-y: auto;
  background: transparent !important;
  padding: 4px 4px 16px !important;
  box-shadow: none !important;
  display: block !important;
  z-index: 40;
}
#jcow_app_links a,
#shortcuts_links a {
  display: flex !important;
  align-items: center !important;
  gap: 10px !important;
  padding: 9px 10px !important;
  border-radius: 10px !important;
  color: var(--fb-text) !important;
  font-size: 14.5px !important;
  font-weight: 600 !important;
  text-decoration: none !important;
  margin: 1px 0 !important;
  transition: background 0.14s ease, color 0.14s ease;
}
#jcow_app_links a:hover,
#shortcuts_links a:hover {
  background: var(--fb-surface-hover) !important;
  color: var(--fb-text) !important;
}
#jcow_app_links a.menuon {
  background: var(--fb-primary-soft) !important;
  color: var(--fb-primary) !important;
}
.app_icon {
  width: 30px !important;
  height: 30px !important;
  flex: 0 0 30px !important;
  border-radius: 8px;
  display: inline-flex !important;
  align-items: center !important;
  justify-content: center !important;
  background: var(--fb-surface-2);
  color: var(--fb-primary);
  font-size: 15px !important;
  padding: 0 !important;
}
.jcow_app_menu_title {
  color: var(--fb-muted) !important;
  font-size: 13px !important;
  font-weight: 700 !important;
  text-transform: uppercase;
  letter-spacing: 0.4px;
  padding: 12px 10px 6px !important;
  border-top: 1px solid var(--fb-border);
  margin-top: 10px !important;
}

#jcow_main {
  flex: 1 1 auto !important;
  min-width: 0 !important;
  width: 100% !important;
  max-width: 100% !important;
  padding: 0 !important;
}
#jcow_main > div[style*="icon.png"] {
  background-image: none !important;
  padding-left: 4px !important;
  font-weight: 700;
  color: var(--fb-text);
}
#jcow_content {
  min-width: 0 !important;
  flex: 1 1 auto !important;
  overflow: visible !important;
}
#jcow_side {
  flex: 0 0 300px !important;
  width: 300px !important;
  margin-left: 14px !important;
  min-width: 0 !important;
}
#jcow_application_box {
  background: transparent !important;
}
#jcow_content .block,
#jcow_side .block,
.story,
.stream_story_box {
  background: var(--fb-surface) !important;
  color: var(--fb-text) !important;
  border-radius: var(--fb-radius) !important;
  box-shadow: var(--fb-shadow) !important;
  border: 1px solid var(--fb-border) !important;
  margin-bottom: 14px !important;
  padding: 14px 16px !important;
  transition: transform 0.16s ease, box-shadow 0.16s ease;
}
.block_title {
  color: var(--fb-text) !important;
  font-weight: 700 !important;
  font-size: 16px !important;
  border-bottom: 1px solid var(--fb-border) !important;
  padding-bottom: 8px !important;
  margin-bottom: 10px !important;
}
.story_header { border-bottom: none !important; margin-bottom: 6px !important; }
.story img, #jcow_content img { max-width: 100%; height: auto; }
.story img { border-radius: calc(var(--fb-radius) - 2px); }
img.avatar, .avatar img, .story_avatar img {
  border-radius: 50% !important;
  object-fit: cover !important;
}
.pidroid-broken-img {
  object-fit: cover;
  background: var(--fb-surface-2);
  border: 1px solid var(--fb-border);
}
.pidroid-broken-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border-radius: 6px;
  background: var(--fb-primary-soft);
  color: var(--fb-primary);
  font-size: 13px;
}

/* Mobile Slide-Out Drawer Backdrop */
.pidroid-drawer-backdrop {
  display: none;
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.48);
  z-index: 440;
  backdrop-filter: blur(2px);
}
body.pidroid-drawer-open .pidroid-drawer-backdrop { display: block; }

/* ====== Buttons, Inputs, Links, Operations ====== */
a { color: var(--fb-primary); }
a:hover { color: var(--fb-primary); filter: brightness(0.92); text-decoration: none; }
.btn-primary, .jcow-btn-primary, input[type="submit"].btn-primary {
  background: var(--fb-primary) !important;
  border-color: var(--fb-primary) !important;
  color: #fff !important;
  border-radius: 8px !important;
  font-weight: 600 !important;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.14);
  transition: transform 0.12s ease, filter 0.15s ease;
}
.btn-primary:hover, .jcow-btn-primary:hover { filter: brightness(1.06); transform: translateY(-1px); }
.btn-primary:active, .jcow-btn-primary:active { transform: scale(0.98); }
.jcow-btn-default, .btn-default {
  background: var(--fb-surface-2) !important;
  color: var(--fb-text) !important;
  border: 1px solid var(--fb-border) !important;
  border-radius: 8px !important;
  font-weight: 600 !important;
  transition: background 0.15s ease;
}
.jcow-btn-default:hover, .btn-default:hover { background: var(--fb-surface-hover) !important; }
input[type="text"], input[type="password"], input[type="email"], input[type="url"],
input[type="number"], input[type="datetime-local"], input[type="search"],
select, textarea, .form-control {
  background: var(--fb-surface-2) !important;
  color: var(--fb-text) !important;
  border: 1px solid var(--fb-border) !important;
  border-radius: 10px !important;
  max-width: 100%;
  transition: border-color 0.15s ease, box-shadow 0.15s ease, background 0.15s ease;
}
input:focus, textarea:focus, select:focus, .form-control:focus {
  border-color: var(--fb-primary) !important;
  background: var(--fb-surface) !important;
  box-shadow: 0 0 0 3px var(--fb-primary-soft) !important;
  outline: none !important;
}
#jcow_main .post_operations li a {
  border-radius: 8px !important;
  padding: 6px 10px !important;
  background: transparent !important;
  border-color: transparent !important;
  color: var(--fb-muted) !important;
  font-weight: 600 !important;
  transition: background 0.15s ease, color 0.15s ease;
}
#jcow_main .post_operations li a:hover {
  background: var(--fb-primary-soft) !important;
  color: var(--fb-primary) !important;
}
#tabmenu {
  background: var(--fb-surface) !important;
  border: 1px solid var(--fb-border) !important;
  border-radius: 999px !important;
  padding: 4px !important;
  box-shadow: var(--fb-shadow) !important;
  display: inline-flex !important;
  flex-wrap: wrap !important;
  gap: 2px !important;
  margin-bottom: 10px !important;
}
#tabmenu a {
  border-radius: 999px !important;
  padding: 6px 14px !important;
  font-weight: 600 !important;
  color: var(--fb-muted) !important;
}
#tabmenu a.menuon, #tabmenu a:hover {
  background: var(--fb-primary-soft) !important;
  color: var(--fb-primary) !important;
}

/* ====== Facebook-Style Split Auth / Landing Page ====== */
.fb-auth-shell {
  min-height: calc(100vh - 120px);
  display: flex;
  flex-direction: column;
  justify-content: center;
  padding: 20px 0;
}
.fb-auth-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(300px, 420px);
  gap: 44px;
  align-items: center;
  width: 100%;
}
.fb-auth-hero {
  padding: 8px 4px;
}
.fb-auth-logo {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.fb-auth-logo-mark {
  width: 54px;
  height: 54px;
  border-radius: 16px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, var(--fb-primary), var(--fb-secondary));
  color: #fff;
  font-size: 29px;
  font-weight: 900;
  box-shadow: 0 8px 20px color-mix(in srgb, var(--fb-primary) 35%, transparent);
}
.fb-auth-logo-name {
  font-size: clamp(34px, 5vw, 48px);
  font-weight: 800;
  letter-spacing: -1px;
  color: var(--fb-primary);
  line-height: 1.05;
}
.fb-auth-tagline {
  font-size: clamp(19px, 2.4vw, 25px);
  font-weight: 400;
  line-height: 1.32;
  color: var(--fb-text);
  margin: 0 0 22px;
  max-width: 480px;
}
.fb-auth-features {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.fb-auth-features li {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  background: var(--fb-surface);
  border: 1px solid var(--fb-border);
  border-radius: 999px;
  padding: 7px 14px;
  font-size: 13px;
  font-weight: 600;
  color: var(--fb-muted);
  box-shadow: var(--fb-shadow);
}
.fb-auth-features li i { color: var(--fb-primary); }
.fb-auth-card {
  background: var(--fb-surface);
  border: 1px solid var(--fb-border);
  border-radius: 14px;
  box-shadow: var(--fb-shadow-lg);
  padding: 22px 20px 24px;
  width: 100%;
}
.fb-auth-card-title {
  margin: 0 0 4px;
  font-size: 22px;
  font-weight: 700;
  color: var(--fb-text);
  text-align: center;
}
.fb-auth-card-sub {
  margin: 0 0 16px;
  font-size: 13.5px;
  color: var(--fb-muted);
  text-align: center;
}
.fb-auth-card form {
  display: flex;
  flex-direction: column;
  gap: 11px;
  margin: 0;
}
.fb-auth-card input[type="text"],
.fb-auth-card input[type="email"],
.fb-auth-card input[type="password"],
.fb-auth-card select {
  width: 100% !important;
  height: 46px !important;
  padding: 0 14px !important;
  font-size: 15px !important;
  border-radius: 8px !important;
  background: var(--fb-surface-2) !important;
  border: 1px solid var(--fb-divider) !important;
  color: var(--fb-text) !important;
}
.fb-auth-row2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}
.fb-auth-row3 {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr;
  gap: 8px;
}
.fb-auth-submit {
  width: 100% !important;
  height: 46px !important;
  border: none !important;
  border-radius: 8px !important;
  background: var(--fb-primary) !important;
  color: #fff !important;
  font-size: 17px !important;
  font-weight: 700 !important;
  cursor: pointer;
  box-shadow: 0 3px 10px color-mix(in srgb, var(--fb-primary) 30%, transparent);
  transition: filter 0.15s ease, transform 0.12s ease;
}
.fb-auth-submit:hover { filter: brightness(1.06); transform: translateY(-1px); }
.fb-auth-submit-green {
  background: var(--fb-green) !important;
  box-shadow: 0 3px 10px rgba(66, 183, 42, 0.28);
}
.fb-auth-submit-green:hover { background: var(--fb-green-hover) !important; }
.fb-auth-forgot {
  display: block;
  text-align: center;
  font-size: 13.5px;
  font-weight: 500;
  color: var(--fb-primary) !important;
  padding: 2px 0;
}
.fb-auth-divider {
  height: 1px;
  background: var(--fb-divider);
  margin: 8px 0;
}
.fb-auth-alt-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  min-height: 44px;
  padding: 10px 18px;
  border-radius: 8px;
  background: var(--fb-green);
  color: #fff !important;
  font-size: 15px;
  font-weight: 700;
  text-decoration: none !important;
  margin: 4px auto 0;
  transition: background 0.15s ease, transform 0.12s ease;
}
.fb-auth-alt-btn:hover { background: var(--fb-green-hover); color: #fff !important; transform: translateY(-1px); }
.fb-auth-alt-blue { background: var(--fb-primary); }
.fb-auth-alt-blue:hover { background: var(--fb-primary); filter: brightness(1.07); }
.fb-auth-genders {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}
.fb-auth-genders label {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  height: 40px;
  border: 1px solid var(--fb-divider);
  border-radius: 8px;
  background: var(--fb-surface-2);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  margin: 0;
}
.fb-auth-caption {
  font-size: 12.5px;
  color: var(--fb-muted);
  font-weight: 600;
  margin: 2px 0 -4px;
}
.fb-auth-note {
  text-align: center;
  margin-top: 16px;
  font-size: 13px;
  color: var(--fb-muted);
}

/* ====== Announcement & Quick Nav & Bottom Nav ====== */
.pidroid-announce {
  display: flex; align-items: center; justify-content: space-between; gap: 10px;
  background: linear-gradient(135deg, var(--fb-primary), var(--fb-secondary));
  color: #fff; padding: 10px 14px; border-radius: var(--fb-radius);
  margin-bottom: 12px; font-weight: 600; font-size: 13.5px;
  box-shadow: var(--fb-shadow);
}
.pidroid-announce button {
  background: rgba(255,255,255,.22); border: none; color: #fff;
  width: 28px; height: 28px; flex: 0 0 28px; border-radius: 50%; cursor: pointer; font-weight: 700;
}
.pidroid-quicknav {
  display: flex; flex-wrap: nowrap; overflow-x: auto; gap: 7px;
  padding: 8px 10px; margin-bottom: 12px;
  background: var(--fb-surface); border: 1px solid var(--fb-border);
  border-radius: var(--fb-radius); box-shadow: var(--fb-shadow);
  align-items: center; scrollbar-width: none;
  -webkit-overflow-scrolling: touch;
}
.pidroid-quicknav::-webkit-scrollbar { display: none; }
.pidroid-qbtn {
  display: inline-flex; align-items: center; gap: 6px;
  padding: 7px 12px; border-radius: 999px; flex: 0 0 auto;
  background: var(--fb-surface-2); color: var(--fb-text) !important;
  font-size: 13px; font-weight: 600; white-space: nowrap;
  text-decoration: none !important; border: none; cursor: pointer;
  transition: background 0.16s ease, color 0.16s ease, transform 0.14s ease;
}
.pidroid-qbtn:hover, .pidroid-qbtn.active {
  background: var(--fb-primary-soft); color: var(--fb-primary) !important;
}
.pidroid-qbtn.active { box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--fb-primary) 28%, transparent); }
.pidroid-qbtn-pwa {
  background: linear-gradient(135deg, var(--fb-primary), var(--fb-secondary)) !important;
  color: #fff !important;
}
.pidroid-qbtn-spacer { flex: 1 1 auto; min-width: 4px; }
.pidroid-card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 230px), 1fr));
  gap: 14px;
}
.pidroid-card {
  background: var(--fb-surface);
  border: 1px solid var(--fb-border);
  border-radius: var(--fb-radius);
  box-shadow: var(--fb-shadow);
  overflow: hidden;
  padding: 14px;
  max-width: 100%;
}
.pidroid-bottom-nav {
  display: none;
  position: fixed; left: 0; right: 0; bottom: 0; z-index: 430;
  background: color-mix(in srgb, var(--fb-surface) 96%, transparent);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  border-top: 1px solid var(--fb-border);
  padding: 6px 4px calc(6px + env(safe-area-inset-bottom, 0px));
  justify-content: space-around;
  box-shadow: 0 -2px 12px rgba(0, 0, 0, 0.08);
}
.pidroid-bnav-item {
  display: flex; flex-direction: column; align-items: center; gap: 2px;
  font-size: 11px; font-weight: 600; color: var(--fb-muted) !important;
  text-decoration: none !important; padding: 5px 10px; border-radius: 10px;
  min-width: 56px;
}
.pidroid-bnav-item i { font-size: 19px; }
.pidroid-bnav-item.active { color: var(--fb-primary) !important; background: var(--fb-primary-soft); }

/* ====== Animated Icons & Micro-Interactions ====== */
@keyframes fbRise {
  from { opacity: 0; transform: translateY(10px); }
  to { opacity: 1; transform: translateY(0); }
}
@keyframes fbPop {
  0% { transform: scale(1); }
  40% { transform: scale(1.26) rotate(-8deg); }
  75% { transform: scale(0.95) rotate(3deg); }
  100% { transform: scale(1); }
}
@keyframes fbPulseRing {
  0%, 100% { box-shadow: 0 0 0 0 color-mix(in srgb, var(--fb-primary) 45%, transparent); }
  50% { box-shadow: 0 0 0 7px rgba(24, 119, 242, 0); }
}
@keyframes fbBell {
  0%, 100% { transform: rotate(0); }
  20% { transform: rotate(14deg); }
  40% { transform: rotate(-12deg); }
  60% { transform: rotate(8deg); }
  80% { transform: rotate(-4deg); }
}
@keyframes fbShimmer {
  0% { background-position: 0% 50%; }
  50% { background-position: 100% 50%; }
  100% { background-position: 0% 50%; }
}
html.pidroid-anim .story,
html.pidroid-anim .pidroid-card,
html.pidroid-anim .fb-auth-card { animation: fbRise 0.28s ease-out; }
html.pidroid-anim .pidroid-qbtn:hover i,
html.pidroid-anim .pidroid-bnav-item:hover i,
html.pidroid-anim #jcow_app_links a:hover .app_icon { transform: translateY(-1px) scale(1.1); transition: transform 0.16s ease; }
html.pidroid-anim a:hover .fa-bell,
html.pidroid-anim a:hover .fa-globe,
html.pidroid-anim .top_icon:hover i { animation: fbBell 0.55s ease; display: inline-block; }
html.pidroid-anim .like_btn.fb-pop,
html.pidroid-anim .pidroid-save-btn.fb-pop,
html.pidroid-anim .fb-pop { animation: fbPop 0.36s ease; }
html.pidroid-anim .p24-card-add,
html.pidroid-anim .pidroid-qbtn-pwa {
  background: linear-gradient(125deg, var(--fb-primary), var(--fb-secondary), var(--fb-primary)) !important;
  background-size: 200% 200% !important;
  animation: fbShimmer 4.5s ease infinite;
}
html.pidroid-anim .p24-plus { animation: fbPulseRing 2.4s ease-in-out infinite; }
@media (prefers-reduced-motion: reduce) {
  html.pidroid-anim .story,
  html.pidroid-anim .pidroid-card,
  html.pidroid-anim .fb-auth-card,
  html.pidroid-anim .p24-card-add,
  html.pidroid-anim .p24-plus,
  html.pidroid-anim .pidroid-qbtn-pwa,
  html.pidroid-anim .top_icon:hover i { animation: none !important; }
}

/* ====== Dark Mode Overrides for Legacy Jcow Elements ====== */
html.pidroid-dark #footer,
html.pidroid-dark .modal-content,
html.pidroid-dark .table,
html.pidroid-dark .table > tbody > tr > td,
html.pidroid-dark .table > tbody > tr > th,
html.pidroid-dark .well,
html.pidroid-dark .panel,
html.pidroid-dark .notice,
html.pidroid-dark #wallpaper {
  background: var(--fb-surface) !important;
  color: var(--fb-text) !important;
  border-color: var(--fb-border) !important;
}
html.pidroid-dark .table-striped > tbody > tr:nth-of-type(odd) { background: rgba(255, 255, 255, 0.03) !important; }
html.pidroid-dark .sub,
html.pidroid-dark .story_time,
html.pidroid-dark .text-muted { color: var(--fb-muted) !important; }
#footer { color: var(--fb-muted) !important; padding: 18px 12px 28px !important; text-align: center; }
.pidroid-footer-note { margin-bottom: 8px; font-size: 13px; }

/* ====== Responsive Breakpoints (Tablets & Phones) ====== */
@media (max-width: 1120px) {
  #jcow_main_box { padding: 12px 10px 48px !important; gap: 12px !important; }
  #jcow_app_menu {
    position: fixed !important;
    top: var(--fb-nav-h) !important;
    left: 0 !important;
    bottom: 0 !important;
    width: 280px !important;
    max-width: 82vw !important;
    max-height: none !important;
    background: var(--fb-surface) !important;
    border-right: 1px solid var(--fb-border) !important;
    box-shadow: var(--fb-shadow-lg) !important;
    padding: 12px 10px 80px !important;
    z-index: 460 !important;
    transform: translateX(-105%);
    transition: transform 0.22s ease;
    display: block !important;
  }
  body.pidroid-drawer-open #jcow_app_menu { transform: translateX(0); }
  #jcow_sec_menu { display: inline-flex !important; }
  #jcow_side { flex: 0 0 270px !important; width: 270px !important; }
}
@media (max-width: 900px) {
  #jcow_main_box { flex-direction: column !important; align-items: stretch !important; }
  #jcow_content, #jcow_side {
    width: 100% !important;
    flex: 1 1 100% !important;
    margin-left: 0 !important;
  }
  .fb-auth-grid {
    grid-template-columns: 1fr;
    gap: 24px;
    max-width: 440px;
    margin: 0 auto;
    text-align: center;
  }
  .fb-auth-logo { justify-content: center; }
  .fb-auth-tagline { margin: 0 auto 14px; }
  .fb-auth-features { justify-content: center; }
}
@media (max-width: 768px) {
  body.pidroid-has-bnav { padding-bottom: 76px !important; }
  .pidroid-bottom-nav { display: flex; }
  #jcow_primary_menu { display: none !important; }
  .pidroid-brand-word { display: none; }
  #jcow_primary_menubar { padding: 0 8px !important; }
  #jcow_main_box { padding: 10px 6px 40px !important; }
  #jcow_content .block, #jcow_side .block, .story, .stream_story_box {
    border-radius: 10px !important;
    padding: 12px !important;
    margin-bottom: 10px !important;
  }
  .pidroid-card-grid { grid-template-columns: 1fr; }
  #jcow_user_panel .top_icon { width: 36px !important; height: 36px !important; }
  #tabmenu { border-radius: 12px !important; width: 100%; justify-content: center; }
  #tabmenu a { padding: 6px 10px !important; font-size: 13px !important; }
}
@media (max-width: 480px) {
  body.pidroid-auth-page #jcow_main_box { padding: 14px 10px 28px !important; }
  .fb-auth-card { padding: 18px 14px 20px; border-radius: 12px; }
  .fb-auth-row2 { grid-template-columns: 1fr; }
  .fb-auth-features li { font-size: 12px; padding: 6px 10px; }
  .pidroid-nav-login, .pidroid-nav-signup { padding: 6px 10px !important; font-size: 12.5px !important; }
  .pidroid-bnav-item { min-width: 0; padding: 4px 6px; font-size: 10.5px; }
}
</style>
<style id="pidroid-custom-css">{$customCss}</style>
<script>
(function() {
  var cfg = {$cfg};
  if (cfg.showAnimations) document.documentElement.classList.add('pidroid-anim');
  try {
    var saved = localStorage.getItem('pidroid_jcow_dark');
    if (saved === '1' || (!saved && (cfg.mode === 'dark' || (cfg.mode === 'auto' && window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches)))) {
      document.documentElement.classList.add('pidroid-dark');
    }
  } catch (e) {}

  function escHtml(s) {
    return String(s || '').replace(/[&<>"']/g, function(ch) {
      return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch];
    });
  }

  function svgDataUri(svg) {
    return 'data:image/svg+xml;charset=UTF-8,' + encodeURIComponent(svg);
  }

  var initial = (cfg.brand || 'C').trim().charAt(0).toUpperCase() || 'C';
  var FALLBACK_AVATAR = svgDataUri('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 80 80"><rect width="80" height="80" rx="40" fill="#e4e6eb"/><circle cx="40" cy="30" r="14" fill="#8d949e"/><path d="M16 70c4-14 14-21 24-21s20 7 24 21z" fill="#8d949e"/></svg>');
  var FALLBACK_PHOTO = svgDataUri('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 180"><rect width="320" height="180" rx="12" fill="#e9ecef"/><circle cx="122" cy="70" r="16" fill="#adb5bd"/><path d="M64 142l52-52 38 38 28-28 54 42z" fill="#adb5bd"/></svg>');
  var FALLBACK_LOGO = svgDataUri('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 40"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="' + cfg.primary + '"/><stop offset="1" stop-color="' + cfg.secondary + '"/></linearGradient></defs><rect width="40" height="40" rx="20" fill="url(#g)"/><text x="20" y="27" text-anchor="middle" fill="#fff" font-family="system-ui,sans-serif" font-size="22" font-weight="800">' + escHtml(initial) + '</text></svg>');

  function fixBrokenImg(img) {
    if (!img || img.dataset.pidroidFixed) return;
    img.dataset.pidroidFixed = '1';
    var src = (img.getAttribute('src') || '').toLowerCase();
    if (src.indexOf('modules/') !== -1 && src.indexOf('icon.png') !== -1) {
      var ic = document.createElement('i');
      ic.className = 'fa fa-th-large pidroid-broken-icon';
      ic.setAttribute('aria-hidden', 'true');
      if (img.parentNode) img.parentNode.replaceChild(ic, img);
      return;
    }
    if (img.closest && img.closest('#jcow_primary_logo')) {
      img.src = FALLBACK_LOGO;
      return;
    }
    if (src.indexOf('avatar') !== -1 || img.classList.contains('avatar') || (img.closest && img.closest('.story_avatar, #jcow_user_panel'))) {
      img.src = FALLBACK_AVATAR;
      return;
    }
    img.classList.add('pidroid-broken-img');
    img.src = FALLBACK_PHOTO;
  }

  document.addEventListener('error', function(e) {
    var t = e.target;
    if (t && t.tagName === 'IMG') fixBrokenImg(t);
  }, true);

  var deferredPrompt = null;
  if (cfg.showPwa && 'serviceWorker' in navigator) {
    window.addEventListener('load', function() {
      navigator.serviceWorker.register((cfg.home || '') + '/sw.js', { scope: '/' }).catch(function(){});
    });
    window.addEventListener('beforeinstallprompt', function(e) {
      e.preventDefault();
      deferredPrompt = e;
      var btn = document.getElementById('pidroid-pwa-btn');
      if (btn) btn.style.display = 'inline-flex';
    });
  }

  function toggleDark() {
    var on = document.documentElement.classList.toggle('pidroid-dark');
    try { localStorage.setItem('pidroid_jcow_dark', on ? '1' : '0'); } catch (e) {}
    var b = document.getElementById('pidroid-dark-btn');
    if (b) b.innerHTML = on ? '<i class="fa fa-sun-o"></i> Light' : '<i class="fa fa-moon-o"></i> Dark';
  }

  function popEl(el) {
    if (!el || !cfg.showAnimations) return;
    el.classList.remove('fb-pop');
    void el.offsetWidth;
    el.classList.add('fb-pop');
  }

  document.addEventListener('click', function(e) {
    var t = e.target && e.target.closest ? e.target.closest('.like_btn, .pidroid-save-btn, .like_emoji_btn, .fb-anim-btn') : null;
    if (t) popEl(t);
  }, true);

  function renderBrandLogo() {
    var slot = document.getElementById('jcow_primary_logo');
    if (!slot || slot.dataset.pidroidBrand) return;
    slot.dataset.pidroidBrand = '1';
    if (cfg.customLogo) {
      var a = document.createElement('a');
      a.href = cfg.loggedIn ? cfg.links.feed : cfg.links.home;
      a.className = 'pidroid-brand-link';
      a.innerHTML = '<img src="' + escHtml(cfg.customLogo) + '" alt="' + escHtml(cfg.brand) + '" style="height:34px;width:auto;border-radius:8px;" />';
      slot.innerHTML = '';
      slot.appendChild(a);
      return;
    }
    var link = document.createElement('a');
    link.href = cfg.loggedIn ? cfg.links.feed : cfg.links.home;
    link.className = 'pidroid-brand-link';
    link.innerHTML = '<span class="pidroid-brand-mark">' + escHtml(initial) + '</span>'
      + '<span class="pidroid-brand-word">' + escHtml(cfg.brand) + '</span>';
    slot.innerHTML = '';
    slot.appendChild(link);
  }

  function buildAuthHeroHtml() {
    return '<div class="fb-auth-hero">'
      + '<div class="fb-auth-logo"><span class="fb-auth-logo-mark">' + escHtml(initial) + '</span>'
      + '<span class="fb-auth-logo-name">' + escHtml(cfg.brand) + '</span></div>'
      + '<p class="fb-auth-tagline">' + escHtml(cfg.slogan) + '</p>'
      + '<ul class="fb-auth-features">'
      + '<li><i class="fa fa-bolt"></i> 24h Stories</li>'
      + '<li><i class="fa fa-play-circle"></i> Reels</li>'
      + '<li><i class="fa fa-users"></i> Groups &amp; Events</li>'
      + '<li><i class="fa fa-shopping-bag"></i> Marketplace</li>'
      + '<li><i class="fa fa-bar-chart"></i> Polls</li>'
      + '</ul></div>';
  }

  function upgradeLoginAuthPage(main) {
    var form = main.querySelector('form[action*="member/loginpost"]');
    if (!form || form.dataset.pidroidAuth) return false;
    form.dataset.pidroidAuth = '1';
    var uInput = form.querySelector('input[name="username"]');
    if (uInput) {
      uInput.type = 'text';
      uInput.autocomplete = 'username';
      uInput.placeholder = 'Username or email address';
      uInput.className = 'form-control';
    }
    var pInput = form.querySelector('input[name="password"]');
    if (pInput) {
      pInput.autocomplete = 'current-password';
      pInput.placeholder = 'Password';
      pInput.className = 'form-control';
    }
    var wrap = document.createElement('div');
    wrap.className = 'fb-auth-shell';
    var grid = document.createElement('div');
    grid.className = 'fb-auth-grid';
    grid.innerHTML = buildAuthHeroHtml();

    var right = document.createElement('div');
    var card = document.createElement('div');
    card.className = 'fb-auth-card';
    card.innerHTML = '<h2 class="fb-auth-card-title">Log in</h2>'
      + '<p class="fb-auth-card-sub">Welcome back to ' + escHtml(cfg.brand) + '</p>';

    var cleanForm = document.createElement('form');
    cleanForm.method = 'post';
    cleanForm.action = form.getAttribute('action') || (cfg.links.login + 'post');
    cleanForm.innerHTML =
      '<input type="text" name="username" autocomplete="username" placeholder="Username or email address" required />'
      + '<input type="password" name="password" autocomplete="current-password" placeholder="Password" required />'
      + '<button type="submit" class="fb-auth-submit">Log In</button>'
      + '<a class="fb-auth-forgot" href="' + escHtml(cfg.links.chpass) + '">Forgotten password?</a>'
      + '<div class="fb-auth-divider"></div>'
      + '<a class="fb-auth-alt-btn" href="' + escHtml(cfg.links.signup) + '">Create new account</a>';
    card.appendChild(cleanForm);
    right.appendChild(card);

    var note = document.createElement('div');
    note.className = 'fb-auth-note';
    note.textContent = 'Unlimited members, posts, comments, likes, photos & reels.';
    right.appendChild(note);

    grid.appendChild(right);
    wrap.appendChild(grid);
    main.innerHTML = '';
    main.appendChild(wrap);
    return true;
  }

  function upgradeLandingSignupPage(main) {
    var signupForm = main.querySelector('form[action*="member/signup"]');
    if (!signupForm) return false;
    var wrap = document.createElement('div');
    wrap.className = 'fb-auth-shell';
    var grid = document.createElement('div');
    grid.className = 'fb-auth-grid';
    grid.innerHTML = buildAuthHeroHtml();

    var right = document.createElement('div');
    var card = document.createElement('div');
    card.className = 'fb-auth-card';
    card.innerHTML = '<h2 class="fb-auth-card-title">Create a new account</h2>'
      + '<p class="fb-auth-card-sub">It\'s quick and easy.</p>';

    var existingInputs = signupForm.querySelectorAll('input, select');
    var hasBirthday = !!signupForm.querySelector('select[name="birthmonth"]');
    var hasRules = !!signupForm.querySelector('input[name="agree_rules"]');
    var action = signupForm.getAttribute('action') || cfg.links.signup;

    var f = document.createElement('form');
    f.method = 'post';
    f.action = action;

    var h = '';
    h += '<div class="fb-auth-row2">'
      + '<input type="text" name="fullname" placeholder="Full name" required />'
      + '<input type="text" name="username" placeholder="Username" required />'
      + '</div>';
    h += '<input type="email" name="email" placeholder="Email address" required />';
    h += '<input type="password" name="password" placeholder="New password" required />';

    if (hasBirthday) {
      var nowY = new Date().getFullYear();
      var moOpts = '<option value="0">Month</option>';
      var dOpts = '<option value="0">Day</option>';
      var yOpts = '<option value="0">Year</option>';
      for (var m = 1; m <= 12; m++) { var mm = m < 10 ? '0' + m : '' + m; moOpts += '<option value="' + mm + '">' + mm + '</option>'; }
      for (var d = 1; d <= 31; d++) { var dd = d < 10 ? '0' + d : '' + d; dOpts += '<option value="' + dd + '">' + dd + '</option>'; }
      for (var y = nowY - 8; y > nowY - 100; y--) { yOpts += '<option value="' + y + '">' + y + '</option>'; }
      h += '<div class="fb-auth-caption">Birthday</div>'
        + '<div class="fb-auth-row3">'
        + '<select name="birthmonth">' + moOpts + '</select>'
        + '<select name="birthday">' + dOpts + '</select>'
        + '<select name="birthyear">' + yOpts + '</select>'
        + '</div>';
    }

    h += '<div class="fb-auth-caption">Gender</div>'
      + '<div class="fb-auth-genders">'
      + '<label><input type="radio" name="gender" value="1" /> Male</label>'
      + '<label><input type="radio" name="gender" value="0" /> Female</label>'
      + '<label><input type="radio" name="gender" value="2" checked /> Custom</label>'
      + '</div>';

    if (hasRules) {
      h += '<input type="hidden" name="onpost" value="1" />'
        + '<input type="hidden" name="page_picked" value="1" />'
        + '<label style="font-size:12.5px;color:var(--fb-muted);display:flex;align-items:center;gap:6px;">'
        + '<input type="checkbox" name="agree_rules" value="1" checked /> I agree to the Terms and Privacy Policy.</label>';
    }

    existingInputs.forEach(function(el) {
      if (el.type === 'hidden' && el.name && ['onpost', 'page_picked'].indexOf(el.name) === -1) {
        h += '<input type="hidden" name="' + escHtml(el.name) + '" value="' + escHtml(el.value) + '" />';
      }
    });

    h += '<button type="submit" class="fb-auth-submit fb-auth-submit-green">Sign Up</button>'
      + '<div class="fb-auth-divider"></div>'
      + '<a class="fb-auth-alt-btn fb-auth-alt-blue" href="' + escHtml(cfg.links.login) + '">Already have an account? Log in</a>';

    f.innerHTML = h;
    card.appendChild(f);
    right.appendChild(card);

    grid.appendChild(right);
    wrap.appendChild(grid);

    var noticeHtml = '';
    main.querySelectorAll('.notice, .alert').forEach(function(n) { noticeHtml += n.outerHTML; });
    main.innerHTML = noticeHtml;
    main.appendChild(wrap);
    return true;
  }

  document.addEventListener('DOMContentLoaded', function() {
    // 1. Always render crisp dynamic brand logo
    renderBrandLogo();

    // 2. Scan existing images that already failed before our error handler ran
    document.querySelectorAll('img').forEach(function(img) {
      if (img.complete && img.naturalWidth === 0) fixBrokenImg(img);
    });

    // 3. Fix any login username field accidentally typed as email
    document.querySelectorAll('input[name="username"][type="email"]').forEach(function(el) {
      el.type = 'text';
    });

    // 4. Polish header guest Login / Sign up links
    var userPanel = document.getElementById('jcow_user_panel');
    if (userPanel && !cfg.loggedIn) {
      userPanel.innerHTML = '<div class="pidroid-nav-auth-btns">'
        + '<a class="pidroid-nav-login" href="' + escHtml(cfg.links.login) + '">Log in</a>'
        + '<a class="pidroid-nav-signup" href="' + escHtml(cfg.links.signup) + '">Sign up</a>'
        + '</div>';
    }

    // 5. Wire mobile/tablet slide-out drawer backdrop
    var toggleBtn = document.getElementById('show_jcow_app_menu');
    if (toggleBtn && !document.getElementById('pidroid-drawer-backdrop')) {
      var bd = document.createElement('div');
      bd.id = 'pidroid-drawer-backdrop';
      bd.className = 'pidroid-drawer-backdrop';
      document.body.appendChild(bd);
      bd.addEventListener('click', function() {
        document.body.classList.remove('pidroid-drawer-open');
      });
      toggleBtn.addEventListener('click', function(e) {
        e.preventDefault();
        e.stopPropagation();
        document.body.classList.toggle('pidroid-drawer-open');
      });
    }

    // 6. Custom footer note (keeps Powered by Jcow attribution intact)
    if (cfg.footerNote) {
      var ft = document.getElementById('footer');
      if (ft && !document.getElementById('pidroid-footer-note')) {
        var note = document.createElement('div');
        note.id = 'pidroid-footer-note';
        note.className = 'pidroid-footer-note';
        note.textContent = cfg.footerNote;
        ft.insertBefore(note, ft.firstChild);
      }
    }

    var p = (new URLSearchParams(location.search).get('p') || '').toLowerCase();
    var isAdmin = p.indexOf('admin') === 0;
    var isAuthRoute = !cfg.loggedIn && (
      p === '' || p === 'home' || p.indexOf('member/login') === 0 || p.indexOf('member/signup') === 0 || p.indexOf('member/chpass') === 0
    );
    var mainWrap = document.getElementById('jcow_main');
    if (isAuthRoute && mainWrap) {
      var upgraded = false;
      if (p.indexOf('member/login') === 0) upgraded = upgradeLoginAuthPage(mainWrap);
      else if (p === '' || p === 'home' || p.indexOf('member/signup') === 0) upgraded = upgradeLandingSignupPage(mainWrap);
      if (upgraded || p.indexOf('member/chpass') === 0) {
        document.body.classList.add('pidroid-auth-page');
        return;
      }
    }

    var main = document.getElementById('jcow_content') || mainWrap;
    if (!p) p = 'feed';

    if (main && !isAdmin && cfg.announcement) {
      var dismissKey = 'pidroid_ann_' + cfg.announcement.slice(0, 32);
      var dismissed = false;
      try { dismissed = localStorage.getItem(dismissKey) === '1'; } catch (e) {}
      if (!dismissed && !document.getElementById('pidroid-announce')) {
        var bar = document.createElement('div');
        bar.id = 'pidroid-announce';
        bar.className = 'pidroid-announce';
        var txt = document.createElement('span');
        txt.textContent = cfg.announcement;
        var close = document.createElement('button');
        close.type = 'button';
        close.setAttribute('aria-label', 'Dismiss announcement');
        close.textContent = '×';
        close.addEventListener('click', function() {
          bar.remove();
          try { localStorage.setItem(dismissKey, '1'); } catch (e) {}
        });
        bar.appendChild(txt);
        bar.appendChild(close);
        main.insertBefore(bar, main.firstChild);
      }
    }

    if (main && !isAdmin && cfg.showQuicknav && !document.getElementById('pidroid-quicknav')) {
      var nav = document.createElement('div');
      nav.id = 'pidroid-quicknav';
      nav.className = 'pidroid-quicknav';
      var items = [
        { k: 'feed', href: cfg.links.feed, icon: 'fa-home', label: 'Feed' },
        { k: 'stories24', href: cfg.links.stories24, icon: 'fa-bolt', label: 'Stories' },
        { k: 'reels', href: cfg.links.reels, icon: 'fa-play-circle', label: 'Reels' },
        { k: 'photos', href: cfg.links.photos, icon: 'fa-camera', label: 'Photos' },
        { k: 'groups_hub', href: cfg.links.groups_hub, icon: 'fa-users', label: 'Groups' },
        { k: 'events', href: cfg.links.events, icon: 'fa-calendar', label: 'Events' },
        { k: 'polls', href: cfg.links.polls, icon: 'fa-bar-chart', label: 'Polls' },
        { k: 'marketplace', href: cfg.links.marketplace, icon: 'fa-shopping-bag', label: 'Market' },
        { k: 'saved', href: cfg.links.saved, icon: 'fa-bookmark', label: 'Saved' }
      ];
      items.forEach(function(it) {
        var a = document.createElement('a');
        a.href = it.href;
        var active = (it.k === 'events') ? p.indexOf('groups_hub/events') === 0 : (it.k === 'groups_hub' ? (p.indexOf('groups_hub') === 0 && p.indexOf('groups_hub/events') !== 0) : p.indexOf(it.k) === 0);
        a.className = 'pidroid-qbtn' + (active ? ' active' : '');
        a.innerHTML = '<i class="fa ' + it.icon + '"></i> ' + it.label;
        nav.appendChild(a);
      });
      var sp = document.createElement('div');
      sp.className = 'pidroid-qbtn-spacer';
      nav.appendChild(sp);

      if (cfg.showPwa) {
        var pb = document.createElement('button');
        pb.type = 'button';
        pb.id = 'pidroid-pwa-btn';
        pb.className = 'pidroid-qbtn pidroid-qbtn-pwa';
        pb.style.display = deferredPrompt ? 'inline-flex' : 'none';
        pb.innerHTML = '<i class="fa fa-download"></i> Install App';
        pb.addEventListener('click', function() {
          if (!deferredPrompt) return;
          deferredPrompt.prompt();
          deferredPrompt.userChoice.finally(function() {
            deferredPrompt = null;
            pb.style.display = 'none';
          });
        });
        nav.appendChild(pb);
      }

      if (cfg.showDarkToggle) {
        var dk = document.createElement('button');
        dk.type = 'button';
        dk.id = 'pidroid-dark-btn';
        dk.className = 'pidroid-qbtn';
        var isDark = document.documentElement.classList.contains('pidroid-dark');
        dk.innerHTML = isDark ? '<i class="fa fa-sun-o"></i> Light' : '<i class="fa fa-moon-o"></i> Dark';
        dk.addEventListener('click', toggleDark);
        nav.appendChild(dk);
      }

      var ann = document.getElementById('pidroid-announce');
      if (ann && ann.nextSibling) main.insertBefore(nav, ann.nextSibling);
      else main.insertBefore(nav, main.firstChild);
    }

    if (!isAdmin && cfg.showBottomNav && !document.getElementById('pidroid-bottom-nav')) {
      document.body.classList.add('pidroid-has-bnav');
      var bn = document.createElement('nav');
      bn.id = 'pidroid-bottom-nav';
      bn.className = 'pidroid-bottom-nav';
      var bItems = [
        { k: 'feed', href: cfg.links.feed, icon: 'fa-home', label: 'Feed' },
        { k: 'stories24', href: cfg.links.stories24, icon: 'fa-bolt', label: 'Stories' },
        { k: 'reels', href: cfg.links.reels, icon: 'fa-play-circle', label: 'Reels' },
        { k: 'groups_hub', href: cfg.links.groups_hub, icon: 'fa-users', label: 'Groups' },
        { k: 'marketplace', href: cfg.links.marketplace, icon: 'fa-shopping-bag', label: 'Market' }
      ];
      bItems.forEach(function(it) {
        var a = document.createElement('a');
        a.href = it.href;
        a.className = 'pidroid-bnav-item' + (p.indexOf(it.k) === 0 ? ' active' : '');
        a.innerHTML = '<i class="fa ' + it.icon + '"></i><span>' + it.label + '</span>';
        bn.appendChild(a);
      });
      document.body.appendChild(bn);
    }
  });
})();
</script>
HTML;
}
