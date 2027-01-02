<?php
function stories24_menu() {
    return [
        'stories24' => ['name' => 'Stories', 'type' => 'main', 'icon' => 'fa fa-bolt'],
    ];
}

function stories24_header() {
    $base = function_exists('ubase') ? ubase() : '/index.php?p=';
    $home = function_exists('uhome') ? uhome() : '';
    $cfg = json_encode([
        'feedJson' => $base . 'stories24/json',
        'viewBase' => $base . 'stories24/view/',
        'page' => $base . 'stories24',
        'home' => $home,
    ], JSON_HEX_TAG | JSON_HEX_APOS | JSON_HEX_QUOT);
    return <<<HTML
<style>
.p24-strip { display:flex; gap:10px; overflow-x:auto; padding:10px; margin-bottom:14px; background:var(--fb-surface,#fff); border:1px solid var(--fb-border,#e4e6eb); border-radius:12px; box-shadow:0 1px 2px rgba(0,0,0,.08); scrollbar-width:none; }
.p24-strip::-webkit-scrollbar { display:none; }
.p24-card { flex:0 0 112px; height:176px; border-radius:12px; position:relative; overflow:hidden; display:flex; flex-direction:column; justify-content:flex-end; padding:10px; color:#fff !important; text-decoration:none !important; font-weight:600; font-size:12px; box-shadow:0 2px 6px rgba(0,0,0,.12); background-size:cover; background-position:center; }
.p24-card::after { content:""; position:absolute; inset:0; background:linear-gradient(180deg, rgba(0,0,0,.05) 35%, rgba(0,0,0,.55) 100%); }
.p24-card > span { position:relative; z-index:2; text-shadow:0 1px 2px rgba(0,0,0,.6); }
.p24-card-add { background:linear-gradient(135deg,#1877f2,#6c5ce7); align-items:center; justify-content:center; text-align:center; }
.p24-card-add::after { display:none; }
.p24-plus { width:38px; height:38px; border-radius:50%; background:#fff; color:#1877f2; display:flex; align-items:center; justify-content:center; font-size:18px; margin-bottom:8px; }
</style>
<script>
(function(){
  var cfg = {$cfg};
  document.addEventListener('DOMContentLoaded', function(){
    var p = (new URLSearchParams(location.search).get('p') || 'feed').toLowerCase();
    if (p !== 'feed' && p !== '' && p !== 'home') return;
    var main = document.getElementById('jcow_content') || document.getElementById('jcow_main');
    if (!main || document.getElementById('p24-strip')) return;
    fetch(cfg.feedJson, { credentials: 'same-origin' })
      .then(function(r){ return r.ok ? r.json() : null; })
      .then(function(d){
        if (!d || !Array.isArray(d.stories)) return;
        var strip = document.createElement('div');
        strip.id = 'p24-strip';
        strip.className = 'p24-strip';
        var add = document.createElement('a');
        add.href = cfg.page;
        add.className = 'p24-card p24-card-add';
        add.innerHTML = '<div class="p24-plus"><i class="fa fa-plus"></i></div><span>Create Story</span>';
        strip.appendChild(add);
        d.stories.forEach(function(s){
          var a = document.createElement('a');
          a.href = cfg.viewBase + s.id;
          a.className = 'p24-card';
          if (s.image_url) {
            a.style.backgroundImage = 'url("' + s.image_url.replace(/"/g, '') + '")';
          } else {
            a.style.background = s.bg_style;
          }
          var sp = document.createElement('span');
          sp.textContent = s.author || 'Story';
          a.appendChild(sp);
          strip.appendChild(a);
        });
        var qn = document.getElementById('pidroid-quicknav');
        if (qn && qn.nextSibling) main.insertBefore(strip, qn.nextSibling);
        else main.insertBefore(strip, main.firstChild);
      }).catch(function(){});
  });
})();
</script>
HTML;
}
