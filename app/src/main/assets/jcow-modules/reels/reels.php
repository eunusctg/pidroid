<?php
class reels {
    private function csrf() {
        if (empty($_SESSION['pidroid_csrf'])) {
            $_SESSION['pidroid_csrf'] = bin2hex(random_bytes(16));
        }
        return $_SESSION['pidroid_csrf'];
    }

    private function esc($s) {
        return htmlspecialchars((string)$s, ENT_QUOTES, 'UTF-8');
    }

    private function embedHtml($videoPath, $videoUrl) {
        if ($videoPath !== '') {
            $src = uhome() . '/' . ltrim($videoPath, '/');
            return '<video src="' . $this->esc($src) . '" controls playsinline preload="metadata" style="width:100%;max-height:540px;background:#000;border-radius:12px;"></video>';
        }
        $url = trim((string)$videoUrl);
        if (preg_match('#^https://(?:www\.)?(?:youtube\.com/watch\?v=|youtu\.be/|youtube\.com/shorts/)([A-Za-z0-9_-]{11})#', $url, $m)) {
            return '<iframe src="https://www.youtube-nocookie.com/embed/' . $m[1] . '" style="width:100%;height:420px;border:0;border-radius:12px;" allowfullscreen loading="lazy"></iframe>';
        }
        if (preg_match('#^https://(?:www\.)?vimeo\.com/([0-9]+)#', $url, $m)) {
            return '<iframe src="https://player.vimeo.com/video/' . $m[1] . '" style="width:100%;height:420px;border:0;border-radius:12px;" allowfullscreen loading="lazy"></iframe>';
        }
        if (preg_match('#^https://[^\s"\'<>]+\.(mp4|webm|ogg)(\?[^\s"\'<>]*)?$#i', $url)) {
            return '<video src="' . $this->esc($url) . '" controls playsinline preload="metadata" style="width:100%;max-height:540px;background:#000;border-radius:12px;"></video>';
        }
        return '';
    }

    function index() {
        global $client;
        nav('Reels');
        set_title('Reels & Short Videos');
        $csrf = $this->csrf();
        $msg = '';

        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id'])) {
            if (!hash_equals($csrf, (string)($_POST['csrf'] ?? ''))) {
                $msg = '<div class="alert alert-danger">Security token expired.</div>';
            } else {
                $caption = trim(mb_substr((string)($_POST['caption'] ?? ''), 0, 400));
                $videoUrl = trim(mb_substr((string)($_POST['video_url'] ?? ''), 0, 500));
                $videoPath = '';
                if (!empty($_FILES['video']) && is_uploaded_file($_FILES['video']['tmp_name'])) {
                    if ((int)$_FILES['video']['size'] > 25 * 1024 * 1024) {
                        $msg = '<div class="alert alert-warning">Video must be 25 MB or smaller.</div>';
                    } else {
                        $mime = '';
                        if (function_exists('finfo_open')) {
                            $fi = finfo_open(FILEINFO_MIME_TYPE);
                            if ($fi) {
                                $mime = (string)finfo_file($fi, $_FILES['video']['tmp_name']);
                                finfo_close($fi);
                            }
                        }
                        $map = ['video/mp4' => 'mp4', 'video/webm' => 'webm', 'video/ogg' => 'ogg'];
                        if (!isset($map[$mime])) {
                            $msg = '<div class="alert alert-danger">Only MP4, WebM, or OGG videos are allowed.</div>';
                        } else {
                            @mkdir('/opt/jcow/uploads/reels', 0755, true);
                            $fn = bin2hex(random_bytes(12)) . '.' . $map[$mime];
                            if (@move_uploaded_file($_FILES['video']['tmp_name'], '/opt/jcow/uploads/reels/' . $fn)) {
                                $videoPath = 'uploads/reels/' . $fn;
                            }
                        }
                    }
                }
                if ($msg === '') {
                    if ($videoPath === '' && $this->embedHtml('', $videoUrl) === '') {
                        $msg = '<div class="alert alert-warning">Upload an MP4/WebM video or paste a valid https:// YouTube, Vimeo, or MP4 link.</div>';
                    } else {
                        sql_query("INSERT INTO jcow_ext_reels (uid,caption,video_path,video_url,created) VALUES (?,?,?,?,?)", [
                            (int)$client['id'], $caption, $videoPath, $videoPath === '' ? $videoUrl : '', time()
                        ]);
                        $msg = '<div class="alert alert-success">Reel published!</div>';
                    }
                }
            }
        }

        $html = $msg;
        if (!empty($client['id'])) {
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;"><h3 style="margin-top:0;"><i class="fa fa-play-circle"></i> Share a Reel</h3>'
                . '<form method="post" enctype="multipart/form-data" action="' . url('reels') . '" style="display:flex;flex-direction:column;gap:8px;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<input type="text" name="caption" placeholder="Add a caption..." class="form-control" />'
                . '<div style="display:flex;flex-wrap:wrap;gap:10px;align-items:center;">'
                . '<label style="margin:0;font-weight:normal;">Upload MP4/WebM: <input type="file" name="video" accept="video/mp4,video/webm,video/ogg" /></label>'
                . '<input type="url" name="video_url" placeholder="or https://youtube.com/shorts/... / .mp4" class="form-control" style="flex:1 1 200px;min-width:0;width:100%;" />'
                . '</div><div><button type="submit" class="btn btn-primary btn-sm fb-anim-btn"><i class="fa fa-upload"></i> Post Reel</button></div>'
                . '</form></div>';
        }

        $res = sql_query("SELECT r.*, a.fullname, a.username, "
            . "(SELECT COUNT(*) FROM jcow_ext_reel_likes l WHERE l.reel_id=r.id) AS likes, "
            . "(SELECT COUNT(*) FROM jcow_ext_reel_comments c WHERE c.reel_id=r.id) AS comments "
            . "FROM jcow_ext_reels r LEFT JOIN jcow_accounts a ON a.id=r.uid ORDER BY r.id DESC LIMIT 40");
        $any = false;
        $html .= '<div style="max-width:520px;margin:0 auto;display:flex;flex-direction:column;gap:16px;">';
        while ($r = sql_fetch_array($res)) {
            $any = true;
            $rid = (int)$r['id'];
            $author = $r['fullname'] ?: ($r['username'] ?: 'Member');
            $liked = false;
            if (!empty($client['id'])) {
                $liked = (bool)sql_counts(sql_query("SELECT 1 FROM jcow_ext_reel_likes WHERE reel_id=? AND uid=?", [$rid, (int)$client['id']]));
            }
            $canDel = !empty($client['id']) && ((int)$client['id'] === (int)$r['uid'] || allow_access(3));
            $html .= '<div class="pidroid-card">'
                . '<div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">'
                . '<strong>' . $this->esc($author) . '</strong>'
                . '<span class="sub" style="font-size:12px;">' . date('M j, g:i a', (int)$r['created']) . '</span></div>'
                . $this->embedHtml($r['video_path'], $r['video_url'])
                . ($r['caption'] !== '' ? '<p style="margin:10px 0 8px;">' . nl2br($this->esc($r['caption'])) . '</p>' : '')
                . '<div style="display:flex;gap:8px;align-items:center;margin-top:8px;flex-wrap:wrap;">';
            if (!empty($client['id'])) {
                $html .= '<form method="post" action="' . url('reels/like/' . $rid) . '" style="display:inline;">'
                    . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                    . '<button type="submit" class="btn btn-xs fb-anim-btn ' . ($liked ? 'btn-primary' : 'btn-default') . '"><i class="fa fa-heart"></i> ' . (int)$r['likes'] . '</button></form>';
            } else {
                $html .= '<span class="sub"><i class="fa fa-heart"></i> ' . (int)$r['likes'] . '</span>';
            }
            $html .= '<a href="' . url('reels/view/' . $rid) . '" class="btn btn-xs btn-default"><i class="fa fa-comment"></i> ' . (int)$r['comments'] . ' Comments</a>';
            if ($canDel) {
                $html .= '<form method="post" action="' . url('reels/delete/' . $rid) . '" style="display:inline;" onsubmit="return confirm(\'Delete this reel?\');">'
                    . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                    . '<button type="submit" class="btn btn-xs btn-danger">Delete</button></form>';
            }
            $html .= '</div></div>';
        }
        $html .= '</div>';
        if (!$any) {
            $html .= '<div class="pidroid-card">No reels yet. Share the first short video above!</div>';
        }
        c($html);
        section_close('Reels');
    }

    function view($id = 0) {
        global $client;
        $id = (int)$id;
        $csrf = $this->csrf();
        $r = sql_fetch_array(sql_query("SELECT r.*, a.fullname, a.username FROM jcow_ext_reels r LEFT JOIN jcow_accounts a ON a.id=r.uid WHERE r.id=?", [$id]));
        if (!$r) {
            c('<div class="pidroid-card">Reel not found. <a href="' . url('reels') . '">Back to Reels</a></div>');
            section_close('Reel');
            return;
        }
        $author = $r['fullname'] ?: ($r['username'] ?: 'Member');
        $html = '<div class="pidroid-card" style="max-width:560px;margin:0 auto;">'
            . '<div style="display:flex;justify-content:space-between;margin-bottom:8px;"><strong>' . $this->esc($author) . '</strong><a href="' . url('reels') . '" class="btn btn-xs btn-default">All Reels</a></div>'
            . $this->embedHtml($r['video_path'], $r['video_url'])
            . ($r['caption'] !== '' ? '<p style="margin-top:10px;">' . nl2br($this->esc($r['caption'])) . '</p>' : '')
            . '<hr />';
        if (!empty($client['id'])) {
            $html .= '<form method="post" action="' . url('reels/comment/' . $id) . '" style="display:flex;gap:8px;margin-bottom:12px;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<input type="text" name="body" required class="form-control" placeholder="Add a comment..." style="flex:1;" />'
                . '<button type="submit" class="btn btn-primary btn-sm">Comment</button></form>';
        }
        $cr = sql_query("SELECT c.*, a.fullname, a.username FROM jcow_ext_reel_comments c LEFT JOIN jcow_accounts a ON a.id=c.uid WHERE c.reel_id=? ORDER BY c.id ASC", [$id]);
        while ($c = sql_fetch_array($cr)) {
            $cn = $c['fullname'] ?: ($c['username'] ?: 'Member');
            $html .= '<div style="background:var(--fb-surface-2,#f0f2f5);border-radius:10px;padding:8px 12px;margin-bottom:8px;"><strong>' . $this->esc($cn) . ':</strong> ' . nl2br($this->esc($c['body'])) . '</div>';
        }
        $html .= '</div>';
        c($html);
        section_close('Reel');
    }

    function like($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $exists = sql_counts(sql_query("SELECT 1 FROM jcow_ext_reel_likes WHERE reel_id=? AND uid=?", [$id, (int)$client['id']]));
            if ($exists) {
                sql_query("DELETE FROM jcow_ext_reel_likes WHERE reel_id=? AND uid=?", [$id, (int)$client['id']]);
            } else {
                sql_query("INSERT INTO jcow_ext_reel_likes (reel_id,uid) VALUES (?,?)", [$id, (int)$client['id']]);
            }
        }
        redirect('reels');
    }

    function comment($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $body = trim(mb_substr((string)($_POST['body'] ?? ''), 0, 2000));
            if ($body !== '') {
                sql_query("INSERT INTO jcow_ext_reel_comments (reel_id,uid,body,created) VALUES (?,?,?,?)", [$id, (int)$client['id'], $body, time()]);
            }
        }
        redirect('reels/view/' . $id);
    }

    function delete($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $r = sql_fetch_array(sql_query("SELECT uid, video_path FROM jcow_ext_reels WHERE id=?", [$id]));
            if ($r && ((int)$client['id'] === (int)$r['uid'] || allow_access(3))) {
                if ($r['video_path']) @unlink('/opt/jcow/' . ltrim($r['video_path'], '/'));
                sql_query("DELETE FROM jcow_ext_reel_likes WHERE reel_id=?", [$id]);
                sql_query("DELETE FROM jcow_ext_reel_comments WHERE reel_id=?", [$id]);
                sql_query("DELETE FROM jcow_ext_reels WHERE id=?", [$id]);
            }
        }
        redirect('reels');
    }
}
