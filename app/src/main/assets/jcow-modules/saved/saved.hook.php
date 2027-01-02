<?php
function saved_menu() {
    return [
        'saved' => ['name' => 'Saved', 'type' => 'main', 'icon' => 'fa fa-bookmark'],
    ];
}

function saved_header() {
    global $client;
    if (empty($client['id'])) {
        return '';
    }
    if (empty($_SESSION['pidroid_csrf'])) {
        $_SESSION['pidroid_csrf'] = bin2hex(random_bytes(16));
    }
    $base = function_exists('ubase') ? ubase() : '/index.php?p=';
    $cfg = json_encode([
        'idsUrl' => $base . 'saved/ids',
        'toggleUrl' => $base . 'saved/toggle',
        'csrf' => $_SESSION['pidroid_csrf'],
    ], JSON_HEX_TAG | JSON_HEX_APOS | JSON_HEX_QUOT);
    return <<<HTML
<style>
.pidroid-save-btn { margin-left:6px; display:inline-flex; align-items:center; gap:4px; padding:3px 9px; border-radius:6px; font-size:12px; font-weight:600; cursor:pointer; background:transparent; color:var(--fb-muted,#65676b); border:1px solid transparent; transition:all .15s ease; }
.pidroid-save-btn:hover { background:var(--fb-surface-2,#f0f2f5); color:var(--fb-primary,#1877f2); }
.pidroid-save-btn.saved { color:var(--fb-primary,#1877f2); background:var(--fb-primary-soft,#e7f3ff); border-color:rgba(24,119,242,.2); }
</style>
<script>
(function(){
  var cfg = {$cfg};
  var savedSet = {};
  function decorate() {
    var btns = document.querySelectorAll('.like_btn[sid]');
    btns.forEach(function(lb){
      var sid = lb.getAttribute('sid');
      if (!sid || lb.getAttribute('data-psave')) return;
      lb.setAttribute('data-psave', '1');
      var b = document.createElement('button');
      b.type = 'button';
      b.className = 'pidroid-save-btn' + (savedSet[sid] ? ' saved' : '');
      b.innerHTML = savedSet[sid] ? '<i class="fa fa-bookmark"></i> Saved' : '<i class="fa fa-bookmark-o"></i> Save';
      b.addEventListener('click', function(e){
        e.preventDefault();
        var fd = new FormData();
        fd.append('story_id', sid);
        fd.append('csrf', cfg.csrf);
        fetch(cfg.toggleUrl, { method:'POST', body:fd, credentials:'same-origin' })
          .then(function(r){ return r.ok ? r.json() : null; })
          .then(function(d){
            if (!d || !d.ok) return;
            savedSet[sid] = !!d.saved;
            b.className = 'pidroid-save-btn' + (d.saved ? ' saved' : '');
            b.innerHTML = d.saved ? '<i class="fa fa-bookmark"></i> Saved' : '<i class="fa fa-bookmark-o"></i> Save';
          }).catch(function(){});
      });
      if (lb.parentNode) lb.parentNode.appendChild(b);
    });
  }
  document.addEventListener('DOMContentLoaded', function(){
    fetch(cfg.idsUrl, { credentials:'same-origin' })
      .then(function(r){ return r.ok ? r.json() : null; })
      .then(function(d){
        if (d && Array.isArray(d.ids)) d.ids.forEach(function(i){ savedSet[String(i)] = true; });
        decorate();
      }).catch(decorate);
    var obs = new MutationObserver(decorate);
    if (document.body) obs.observe(document.body, { childList:true, subtree:true });
  });
})();
</script>
HTML;
}
