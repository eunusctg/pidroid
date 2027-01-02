<?php
class stories24 {
    private function csrf() {
        if (empty($_SESSION['pidroid_csrf'])) {
            $_SESSION['pidroid_csrf'] = bin2hex(random_bytes(16));
        }
        return $_SESSION['pidroid_csrf'];
    }

    private function esc($s) {
        return htmlspecialchars((string)$s, ENT_QUOTES, 'UTF-8');
    }

    private function bgs() {
        return [
            'linear-gradient(135deg,#1877f2,#42a5f5)',
            'linear-gradient(135deg,#e91e63,#ff7043)',
            'linear-gradient(135deg,#00b894,#0984e3)',
            'linear-gradient(135deg,#6c5ce7,#a29bfe)',
            'linear-gradient(135deg,#2d3436,#636e72)',
        ];
    }

    private function saveImage($field) {
        if (empty($_FILES[$field]) || !is_uploaded_file($_FILES[$field]['tmp_name'])) {
            return '';
        }
        if ((int)$_FILES[$field]['size'] > 15 * 1024 * 1024) {
            return '';
        }
        $info = @getimagesize($_FILES[$field]['tmp_name']);
        if (!$info || empty($info['mime'])) {
            return '';
        }
        $map = ['image/jpeg' => 'jpg', 'image/png' => 'png', 'image/gif' => 'gif', 'image/webp' => 'webp'];
        if (!isset($map[$info['mime']])) {
            return '';
        }
        @mkdir('/opt/jcow/uploads/stories', 0755, true);
        $name = bin2hex(random_bytes(10)) . '.' . $map[$info['mime']];
        $dest = '/opt/jcow/uploads/stories/' . $name;
        if (@move_uploaded_file($_FILES[$field]['tmp_name'], $dest)) {
            return 'uploads/stories/' . $name;
        }
        return '';
    }

    function json() {
        $now = time();
        $rows = [];
        $res = sql_query("SELECT s.id, s.uid, s.text_body, s.bg_style, s.image_path, s.views, s.created, a.fullname, a.username FROM jcow_ext_stories s LEFT JOIN jcow_accounts a ON a.id=s.uid WHERE s.expires>? ORDER BY s.id DESC LIMIT 30", [$now]);
        while ($r = sql_fetch_array($res)) {
            $rows[] = [
                'id' => (int)$r['id'],
                'author' => $r['fullname'] ?: ($r['username'] ?: 'Member'),
                'text' => (string)$r['text_body'],
                'bg_style' => (string)$r['bg_style'],
                'image_url' => $r['image_path'] ? (uhome() . '/' . ltrim($r['image_path'], '/')) : '',
                'views' => (int)$r['views'],
                'created' => (int)$r['created'],
            ];
        }
        while (ob_get_level() > 0) ob_end_clean();
        header('Content-Type: application/json; charset=utf-8');
        echo json_encode(['stories' => $rows]);
        exit;
    }

    function index() {
        global $client;
        nav('Stories');
        set_title('24-Hour Stories');
        $csrf = $this->csrf();
        $now = time();
        $msg = '';

        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id'])) {
            if (!hash_equals($csrf, (string)($_POST['csrf'] ?? ''))) {
                $msg = '<div class="alert alert-danger">Security token expired.</div>';
            } else {
                $text = trim(mb_substr((string)($_POST['text_body'] ?? ''), 0, 500));
                $bgIdx = (int)($_POST['bg_idx'] ?? 0);
                $bgs = $this->bgs();
                $bg = $bgs[$bgIdx] ?? $bgs[0];
                $img = $this->saveImage('photo');
                if ($text === '' && $img === '') {
                    $msg = '<div class="alert alert-warning">Write a short message or choose a photo.</div>';
                } else {
                    sql_query("INSERT INTO jcow_ext_stories (uid,text_body,bg_style,image_path,created,expires) VALUES (?,?,?,?,?,?)", [
                        (int)$client['id'], $text, $bg, $img, $now, $now + 86400
                    ]);
                    $msg = '<div class="alert alert-success">Story posted! It stays live for 24 hours.</div>';
                }
            }
        }

        $html = $msg;
        if (!empty($client['id'])) {
            $swatches = '';
            foreach ($this->bgs() as $idx => $g) {
                $chk = $idx === 0 ? 'checked' : '';
                $swatches .= '<label style="margin-right:8px;cursor:pointer;"><input type="radio" name="bg_idx" value="' . $idx . '" ' . $chk . ' /> <span style="display:inline-block;width:24px;height:24px;border-radius:50%;vertical-align:middle;background:' . $this->esc($g) . ';"></span></label>';
            }
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;"><h3 style="margin-top:0;"><i class="fa fa-bolt"></i> Create a 24-Hour Story</h3>'
                . '<form method="post" enctype="multipart/form-data" action="' . url('stories24') . '">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<textarea name="text_body" rows="3" maxlength="500" class="form-control" placeholder="Share a quick moment..." style="margin-bottom:10px;"></textarea>'
                . '<div style="margin-bottom:10px;"><strong>Card theme:</strong> ' . $swatches . '</div>'
                . '<div style="margin-bottom:10px;"><strong>Optional photo:</strong> <input type="file" name="photo" accept="image/jpeg,image/png,image/gif,image/webp" /></div>'
                . '<button type="submit" class="btn btn-primary btn-sm"><i class="fa fa-paper-plane"></i> Share Story</button>'
                . '</form></div>';
        } else {
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;">Sign in to share a 24-hour story.</div>';
        }

        $html .= '<div class="pidroid-card-grid">';
        $res = sql_query("SELECT s.*, a.fullname, a.username FROM jcow_ext_stories s LEFT JOIN jcow_accounts a ON a.id=s.uid WHERE s.expires>? ORDER BY s.id DESC LIMIT 60", [$now]);
        $any = false;
        while ($r = sql_fetch_array($res)) {
            $any = true;
            $author = $r['fullname'] ?: ($r['username'] ?: 'Member');
            $style = $r['image_path']
                ? 'background-image:url(\'' . $this->esc(uhome() . '/' . ltrim($r['image_path'], '/')) . '\');background-size:cover;background-position:center;'
                : 'background:' . $this->esc($r['bg_style']) . ';';
            $html .= '<a href="' . url('stories24/view/' . (int)$r['id']) . '" style="display:flex;flex-direction:column;justify-content:space-between;height:240px;border-radius:14px;padding:14px;color:#fff;text-decoration:none;box-shadow:0 2px 8px rgba(0,0,0,.15);' . $style . '">'
                . '<div style="font-weight:700;text-shadow:0 1px 3px rgba(0,0,0,.6);">' . $this->esc($author) . '</div>'
                . '<div style="font-size:15px;font-weight:600;text-shadow:0 1px 3px rgba(0,0,0,.7);">' . $this->esc(mb_substr((string)$r['text_body'], 0, 120)) . '</div>'
                . '<div style="font-size:12px;opacity:.9;text-shadow:0 1px 3px rgba(0,0,0,.6);"><i class="fa fa-eye"></i> ' . (int)$r['views'] . ' views</div></a>';
        }
        $html .= '</div>';
        if (!$any) {
            $html .= '<div class="pidroid-card">No active stories yet. Be the first to post one!</div>';
        }
        c($html);
        section_close('Stories');
    }

    function view($id = 0) {
        global $client;
        $id = (int)$id;
        $res = sql_query("SELECT s.*, a.fullname, a.username FROM jcow_ext_stories s LEFT JOIN jcow_accounts a ON a.id=s.uid WHERE s.id=?", [$id]);
        $r = sql_fetch_array($res);
        if (!$r) {
            c('<div class="pidroid-card">Story not found or expired. <a href="' . url('stories24') . '">Back to Stories</a></div>');
            section_close('Story');
            return;
        }
        sql_query("UPDATE jcow_ext_stories SET views=views+1 WHERE id=?", [$id]);
        $author = $r['fullname'] ?: ($r['username'] ?: 'Member');
        $canDel = !empty($client['id']) && ((int)$client['id'] === (int)$r['uid'] || allow_access(3));
        $csrf = $this->csrf();
        $style = $r['image_path'] ? '' : ('background:' . $this->esc($r['bg_style']) . ';color:#fff;');
        $body = '<div class="pidroid-card" style="max-width:520px;margin:0 auto;text-align:center;' . $style . '">'
            . '<div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px;">'
            . '<strong>' . $this->esc($author) . '</strong>'
            . '<span><i class="fa fa-eye"></i> ' . ((int)$r['views'] + 1) . '</span></div>';
        if ($r['image_path']) {
            $body .= '<img src="' . $this->esc(uhome() . '/' . ltrim($r['image_path'], '/')) . '" style="max-width:100%;max-height:460px;border-radius:12px;margin-bottom:12px;" />';
        }
        if ($r['text_body'] !== '') {
            $body .= '<p style="font-size:20px;font-weight:600;padding:18px 10px;">' . nl2br($this->esc($r['text_body'])) . '</p>';
        }
        $body .= '<div style="margin-top:12px;"><a href="' . url('stories24') . '" class="btn btn-default btn-sm">All Stories</a> ';
        if ($canDel) {
            $body .= '<form method="post" action="' . url('stories24/delete/' . $id) . '" style="display:inline;" onsubmit="return confirm(\'Delete this story?\');">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<button type="submit" class="btn btn-danger btn-sm">Delete</button></form>';
        }
        $body .= '</div></div>';
        c($body);
        section_close('Story');
    }

    function delete($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $res = sql_query("SELECT uid, image_path FROM jcow_ext_stories WHERE id=?", [$id]);
            $r = sql_fetch_array($res);
            if ($r && ((int)$client['id'] === (int)$r['uid'] || allow_access(3))) {
                if ($r['image_path']) {
                    @unlink('/opt/jcow/' . ltrim($r['image_path'], '/'));
                }
                sql_query("DELETE FROM jcow_ext_stories WHERE id=?", [$id]);
            }
        }
        redirect('stories24');
    }
}
