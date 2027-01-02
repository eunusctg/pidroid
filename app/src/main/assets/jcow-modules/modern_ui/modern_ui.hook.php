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
        'brand' => (string)(get_gvar('mui_brand') ?: get_gvar('site_name') ?: 'Jcow'),
        'primary' => modern_ui_hex(get_gvar('mui_primary'), '#1877f2'),
        'secondary' => modern_ui_hex(get_gvar('mui_secondary'), '#6c5ce7'),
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
    $animClass = $o['show_animations'] ? '1' : '0';

    $cfg = json_encode([
        'base' => $base,
        'home' => $home,
        'brand' => $o['brand'],
        'mode' => $o['mode'],
        'showQuicknav' => $o['show_quicknav'],
        'showAnimations' => $o['show_animations'],
        'showPwa' => $o['show_pwa'],
        'showDarkToggle' => $o['show_dark_toggle'],
        'showBottomNav' => $o['show_bottom_nav'],
        'announcement' => $o['announcement'],
        'footerNote' => $o['footer_note'],
        'links' => [
            'feed' => $base . 'feed',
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
  --fb-border: #e4e6eb;
  --fb-text: #050505;
  --fb-muted: #65676b;
  --fb-primary: {$primary};
  --fb-secondary: {$secondary};
  --fb-primary-hover: {$primary};
  --fb-primary-soft: rgba(24, 119, 242, 0.12);
  --fb-radius: {$radius}px;
  --fb-max-w: {$width}px;
  --fb-shadow: 0 1px 3px rgba(0, 0, 0, 0.08), 0 1px 1px rgba(0, 0, 0, 0.04);
  --fb-shadow-lg: 0 8px 28px rgba(0, 0, 0, 0.14);
}
html.pidroid-dark {
  --fb-bg: #18191a;
  --fb-surface: #242526;
  --fb-surface-2: #3a3b3c;
  --fb-border: #3e4042;
  --fb-text: #e4e6eb;
  --fb-muted: #b0b3b8;
  --fb-primary-soft: rgba(45, 136, 255, 0.22);
  --fb-shadow: 0 1px 4px rgba(0, 0, 0, 0.4);
  --fb-shadow-lg: 0 10px 32px rgba(0, 0, 0, 0.55);
}
body {
  font-family: {$fontCss} !important;
  background: var(--fb-bg) !important;
  color: var(--fb-text) !important;
  line-height: 1.48;
  transition: background-color 0.22s ease, color 0.22s ease;
  -webkit-font-smoothing: antialiased;
}
#jcow_primary_menubar_box {
  background: color-mix(in srgb, var(--fb-surface) 92%, transparent) !important;
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.07) !important;
  border-bottom: 1px solid var(--fb-border) !important;
  z-index: 200 !important;
}
#jcow_app_menu { background: var(--fb-bg) !important; }
#jcow_main_box { max-width: calc(var(--fb-max-w) + 380px) !important; }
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
.story img { border-radius: calc(var(--fb-radius) - 2px); max-width: 100%; height: auto; }
a { color: var(--fb-primary); }
a:hover { color: var(--fb-primary); filter: brightness(0.92); text-decoration: none; }
.btn-primary, .jcow-btn-primary {
  background: var(--fb-primary) !important;
  border-color: var(--fb-primary) !important;
  color: #fff !important;
  border-radius: 10px !important;
  font-weight: 600 !important;
  box-shadow: 0 2px 6px rgba(0, 0, 0, 0.12);
  transition: transform 0.12s ease, filter 0.15s ease;
}
.btn-primary:hover, .jcow-btn-primary:hover { filter: brightness(1.06); transform: translateY(-1px); }
.btn-primary:active, .jcow-btn-primary:active { transform: scale(0.97); }
.jcow-btn-default, .btn-default {
  background: var(--fb-surface-2) !important;
  color: var(--fb-text) !important;
  border: 1px solid var(--fb-border) !important;
  border-radius: 10px !important;
  font-weight: 600 !important;
  transition: background 0.15s ease, transform 0.12s ease;
}
.jcow-btn-default:hover, .btn-default:hover { background: var(--fb-border) !important; }
input[type="text"], input[type="password"], input[type="email"], input[type="url"],
input[type="number"], input[type="datetime-local"], select, textarea, .form-control {
  background: var(--fb-surface-2) !important;
  color: var(--fb-text) !important;
  border: 1px solid var(--fb-border) !important;
  border-radius: 10px !important;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}
input:focus, textarea:focus, select:focus, .form-control:focus {
  border-color: var(--fb-primary) !important;
  box-shadow: 0 0 0 3px var(--fb-primary-soft) !important;
  outline: none !important;
}
#jcow_main .post_operations li a {
  border-radius: 8px !important;
  padding: 6px 10px !important;
  transition: background 0.15s ease, transform 0.12s ease;
}
#jcow_main .post_operations li a:hover { background: var(--fb-primary-soft) !important; }
.pidroid-announce {
  display: flex; align-items: center; justify-content: space-between; gap: 10px;
  background: linear-gradient(135deg, var(--fb-primary), var(--fb-secondary));
  color: #fff; padding: 10px 14px; border-radius: var(--fb-radius);
  margin-bottom: 12px; font-weight: 600; font-size: 13.5px;
  box-shadow: var(--fb-shadow);
}
.pidroid-announce button {
  background: rgba(255,255,255,.22); border: none; color: #fff;
  width: 26px; height: 26px; border-radius: 50%; cursor: pointer; font-weight: 700;
}
.pidroid-quicknav {
  display: flex; flex-wrap: nowrap; overflow-x: auto; gap: 7px;
  padding: 8px 10px; margin-bottom: 12px;
  background: var(--fb-surface); border: 1px solid var(--fb-border);
  border-radius: var(--fb-radius); box-shadow: var(--fb-shadow);
  align-items: center; scrollbar-width: none;
}
.pidroid-quicknav::-webkit-scrollbar { display: none; }
.pidroid-qbtn {
  display: inline-flex; align-items: center; gap: 6px;
  padding: 7px 12px; border-radius: 999px;
  background: var(--fb-surface-2); color: var(--fb-text) !important;
  font-size: 13px; font-weight: 600; white-space: nowrap;
  text-decoration: none !important; border: none; cursor: pointer;
  transition: background 0.16s ease, color 0.16s ease, transform 0.14s ease;
}
.pidroid-qbtn:hover, .pidroid-qbtn.active {
  background: var(--fb-primary-soft); color: var(--fb-primary) !important;
}
.pidroid-qbtn.active { box-shadow: inset 0 0 0 1px rgba(24, 119, 242, 0.2); }
.pidroid-qbtn-pwa {
  background: linear-gradient(135deg, var(--fb-primary), var(--fb-secondary)) !important;
  color: #fff !important;
}
.pidroid-qbtn-spacer { flex: 1 1 auto; }
.pidroid-card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(230px, 1fr));
  gap: 14px;
}
.pidroid-card {
  background: var(--fb-surface);
  border: 1px solid var(--fb-border);
  border-radius: var(--fb-radius);
  box-shadow: var(--fb-shadow);
  overflow: hidden;
  padding: 14px;
}
.pidroid-bottom-nav {
  display: none;
  position: fixed; left: 0; right: 0; bottom: 0; z-index: 300;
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
  text-decoration: none !important; padding: 4px 10px; border-radius: 10px;
}
.pidroid-bnav-item i { font-size: 19px; }
.pidroid-bnav-item.active { color: var(--fb-primary) !important; background: var(--fb-primary-soft); }

/* Animated icons & micro-interactions */
@keyframes fbRise {
  from { opacity: 0; transform: translateY(10px); }
  to { opacity: 1; transform: translateY(0); }
}
@keyframes fbPop {
  0% { transform: scale(1); }
  40% { transform: scale(1.28) rotate(-8deg); }
  75% { transform: scale(0.95) rotate(3deg); }
  100% { transform: scale(1); }
}
@keyframes fbPulseRing {
  0%, 100% { box-shadow: 0 0 0 0 rgba(24, 119, 242, 0.45); }
  50% { box-shadow: 0 0 0 6px rgba(24, 119, 242, 0); }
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
html.pidroid-anim .pidroid-card { animation: fbRise 0.28s ease-out; }
html.pidroid-anim .pidroid-qbtn:hover i,
html.pidroid-anim .pidroid-bnav-item:hover i { transform: translateY(-2px) scale(1.12); transition: transform 0.16s ease; }
html.pidroid-anim .fa-bell:hover,
html.pidroid-anim a:hover .fa-bell { animation: fbBell 0.55s ease; display: inline-block; }
html.pidroid-anim .like_btn.fb-pop,
html.pidroid-anim .pidroid-save-btn.fb-pop,
html.pidroid-anim .fb-pop { animation: fbPop 0.36s ease; }
html.pidroid-anim .p24-card-add {
  background: linear-gradient(125deg, var(--fb-primary), var(--fb-secondary), var(--fb-primary)) !important;
  background-size: 200% 200% !important;
  animation: fbShimmer 5s ease infinite;
}
html.pidroid-anim .p24-plus { animation: fbPulseRing 2.4s ease-in-out infinite; }
html.pidroid-anim .pidroid-qbtn-pwa {
  background-size: 200% 200% !important;
  animation: fbShimmer 4s ease infinite;
}
@media (prefers-reduced-motion: reduce) {
  html.pidroid-anim .story,
  html.pidroid-anim .pidroid-card,
  html.pidroid-anim .p24-card-add,
  html.pidroid-anim .p24-plus,
  html.pidroid-anim .pidroid-qbtn-pwa { animation: none !important; }
}

html.pidroid-dark #footer,
html.pidroid-dark .modal-content,
html.pidroid-dark .table,
html.pidroid-dark .table > tbody > tr > td,
html.pidroid-dark .table > tbody > tr > th,
html.pidroid-dark .well,
html.pidroid-dark .panel {
  background: var(--fb-surface) !important;
  color: var(--fb-text) !important;
  border-color: var(--fb-border) !important;
}
html.pidroid-dark .table-striped > tbody > tr:nth-of-type(odd) { background: rgba(255, 255, 255, 0.03) !important; }
html.pidroid-dark .sub { color: var(--fb-muted) !important; }
#footer { color: var(--fb-muted) !important; padding: 18px 12px 26px !important; }
.pidroid-footer-note { margin-bottom: 8px; font-size: 13px; }
@media (max-width: 768px) {
  body.pidroid-has-bnav { padding-bottom: 72px !important; }
  .pidroid-bottom-nav { display: flex; }
  #jcow_main_box { padding: 0 6px !important; }
  #jcow_content .block, .story { border-radius: 10px !important; padding: 12px !important; }
  .pidroid-card-grid { grid-template-columns: 1fr; }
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

  var deferredPrompt = null;
  if (cfg.showPwa && 'serviceWorker' in navigator) {
    window.addEventListener('load', function() {
      navigator.serviceWorker.register(cfg.home + '/sw.js', { scope: '/' }).catch(function(){});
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

  document.addEventListener('DOMContentLoaded', function() {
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
    var isAdmin = location.search.indexOf('p=admin') !== -1;
    var main = document.getElementById('jcow_content') || document.getElementById('jcow_main');
    var p = (new URLSearchParams(location.search).get('p') || 'feed').toLowerCase();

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
