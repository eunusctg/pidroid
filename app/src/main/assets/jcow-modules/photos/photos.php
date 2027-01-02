<?php
class photos {
    private function csrf() {
        if (empty($_SESSION['pidroid_csrf'])) {
            $_SESSION['pidroid_csrf'] = bin2hex(random_bytes(16));
        }
        return $_SESSION['pidroid_csrf'];
    }

    private function esc($s) {
        return htmlspecialchars((string)$s, ENT_QUOTES, 'UTF-8');
    }

    function index() {
        global $client;
        nav('Photos');
        set_title('Photo Gallery');
        $csrf = $this->csrf();
        $msg = '';

        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id'])) {
            if (!hash_equals($csrf, (string)($_POST['csrf'] ?? ''))) {
                $msg = '<div class="alert alert-danger">Security token expired.</div>';
            } elseif (empty($_FILES['photo']) || !is_uploaded_file($_FILES['photo']['tmp_name'])) {
                $msg = '<div class="alert alert-warning">Choose a photo to upload.</div>';
            } elseif ((int)$_FILES['photo']['size'] > 25 * 1024 * 1024) {
                $msg = '<div class="alert alert-warning">Photo must be 25 MB or smaller.</div>';
            } else {
                $info = @getimagesize($_FILES['photo']['tmp_name']);
                $map = ['image/jpeg' => 'jpg', 'image/png' => 'png', 'image/gif' => 'gif', 'image/webp' => 'webp'];
                if (!$info || empty($info['mime']) || !isset($map[$info['mime']])) {
                    $msg = '<div class="alert alert-danger">Only JPEG, PNG, GIF, and WebP images are supported.</div>';
                } else {
                    @mkdir('/opt/jcow/uploads/photos', 0755, true);
                    $fname = bin2hex(random_bytes(12)) . '.' . $map[$info['mime']];
                    if (@move_uploaded_file($_FILES['photo']['tmp_name'], '/opt/jcow/uploads/photos/' . $fname)) {
                        $album = trim(mb_substr((string)($_POST['album'] ?? 'General'), 0, 80)) ?: 'General';
                        $caption = trim(mb_substr((string)($_POST['caption'] ?? ''), 0, 500));
                        sql_query("INSERT INTO jcow_ext_photos (uid,album,caption,image_path,created) VALUES (?,?,?,?,?)", [
                            (int)$client['id'], $album, $caption, 'uploads/photos/' . $fname, time()
                        ]);
                        $msg = '<div class="alert alert-success">Photo uploaded!</div>';
                    } else {
                        $msg = '<div class="alert alert-danger">Upload failed.</div>';
                    }
                }
            }
        }

        $html = $msg;
        if (!empty($client['id'])) {
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;"><h3 style="margin-top:0;"><i class="fa fa-camera"></i> Upload Photo</h3>'
                . '<form method="post" enctype="multipart/form-data" action="' . url('photos') . '" style="display:flex;flex-wrap:wrap;gap:10px;align-items:center;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<input type="file" name="photo" accept="image/jpeg,image/png,image/gif,image/webp" required />'
                . '<input type="text" name="album" placeholder="Album (e.g. Travel)" class="form-control" style="flex:1 1 140px;min-width:0;width:100%;" />'
                . '<input type="text" name="caption" placeholder="Caption..." class="form-control" style="flex:2 1 180px;min-width:0;width:100%;" />'
                . '<button type="submit" class="btn btn-primary btn-sm"><i class="fa fa-upload"></i> Upload</button>'
                . '</form></div>';
        }

        $albumFilter = trim((string)($_GET['album'] ?? ''));
        $albums = [];
        $ar = sql_query("SELECT DISTINCT album FROM jcow_ext_photos ORDER BY album ASC");
        while ($a = sql_fetch_array($ar)) {
            $albums[] = $a['album'];
        }
        if ($albums) {
            $html .= '<div style="margin-bottom:12px;display:flex;flex-wrap:wrap;gap:6px;">'
                . '<a class="pidroid-qbtn' . ($albumFilter === '' ? ' active' : '') . '" href="' . url('photos') . '">All</a>';
            foreach ($albums as $al) {
                $html .= '<a class="pidroid-qbtn' . ($albumFilter === $al ? ' active' : '') . '" href="' . url('photos') . '&album=' . rawurlencode($al) . '">' . $this->esc($al) . '</a>';
            }
            $html .= '</div>';
        }

        $params = [];
        $where = '';
        if ($albumFilter !== '') {
            $where = 'WHERE p.album=?';
            $params[] = $albumFilter;
        }
        $res = sql_query("SELECT p.*, a.fullname, a.username, "
            . "(SELECT COUNT(*) FROM jcow_ext_photo_likes l WHERE l.photo_id=p.id) AS likes, "
            . "(SELECT COUNT(*) FROM jcow_ext_photo_comments c WHERE c.photo_id=p.id) AS comments "
            . "FROM jcow_ext_photos p LEFT JOIN jcow_accounts a ON a.id=p.uid $where ORDER BY p.id DESC LIMIT 120", $params);
        $html .= '<div class="pidroid-card-grid">';
        $any = false;
        while ($r = sql_fetch_array($res)) {
            $any = true;
            $author = $r['fullname'] ?: ($r['username'] ?: 'Member');
            $img = uhome() . '/' . ltrim($r['image_path'], '/');
            $html .= '<a href="' . url('photos/view/' . (int)$r['id']) . '" class="pidroid-card" style="padding:0;text-decoration:none;color:inherit;">'
                . '<div style="height:200px;background-image:url(\'' . $this->esc($img) . '\');background-size:cover;background-position:center;"></div>'
                . '<div style="padding:10px 12px;">'
                . '<div style="font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' . $this->esc($r['caption'] ?: $r['album']) . '</div>'
                . '<div class="sub" style="font-size:12px;">' . $this->esc($author) . ' &middot; <i class="fa fa-thumbs-up"></i> ' . (int)$r['likes'] . ' &middot; <i class="fa fa-comment"></i> ' . (int)$r['comments'] . '</div>'
                . '</div></a>';
        }
        $html .= '</div>';
        if (!$any) {
            $html .= '<div class="pidroid-card">No photos yet. Upload your first photo above!</div>';
        }
        c($html);
        section_close('Photos');
    }

    function view($id = 0) {
        global $client;
        $id = (int)$id;
        $csrf = $this->csrf();
        $res = sql_query("SELECT p.*, a.fullname, a.username FROM jcow_ext_photos p LEFT JOIN jcow_accounts a ON a.id=p.uid WHERE p.id=?", [$id]);
        $r = sql_fetch_array($res);
        if (!$r) {
            c('<div class="pidroid-card">Photo not found. <a href="' . url('photos') . '">Back to Gallery</a></div>');
            section_close('Photo');
            return;
        }
        $author = $r['fullname'] ?: ($r['username'] ?: 'Member');
        $img = uhome() . '/' . ltrim($r['image_path'], '/');
        $likes = (int)sql_fetch_array(sql_query("SELECT COUNT(*) AS n FROM jcow_ext_photo_likes WHERE photo_id=?", [$id]))['n'];
        $liked = false;
        if (!empty($client['id'])) {
            $liked = (bool)sql_counts(sql_query("SELECT 1 FROM jcow_ext_photo_likes WHERE photo_id=? AND uid=?", [$id, (int)$client['id']]));
        }
        $canDel = !empty($client['id']) && ((int)$client['id'] === (int)$r['uid'] || allow_access(3));

        $html = '<div class="pidroid-card" style="max-width:760px;margin:0 auto;">'
            . '<div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;">'
            . '<div><strong>' . $this->esc($author) . '</strong> <span class="sub">in ' . $this->esc($r['album']) . '</span></div>'
            . '<a href="' . url('photos') . '" class="btn btn-default btn-xs">Back to Gallery</a></div>'
            . '<img src="' . $this->esc($img) . '" style="max-width:100%;border-radius:12px;display:block;margin:0 auto 12px;" />';
        if ($r['caption'] !== '') {
            $html .= '<p style="font-size:15px;">' . nl2br($this->esc($r['caption'])) . '</p>';
        }
        $html .= '<div style="display:flex;gap:8px;align-items:center;margin:10px 0;">';
        if (!empty($client['id'])) {
            $html .= '<form method="post" action="' . url('photos/like/' . $id) . '" style="display:inline;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<button type="submit" class="btn btn-sm ' . ($liked ? 'btn-primary' : 'btn-default') . '"><i class="fa fa-thumbs-up"></i> ' . ($liked ? 'Liked' : 'Like') . ' (' . $likes . ')</button></form>';
        } else {
            $html .= '<span class="sub"><i class="fa fa-thumbs-up"></i> ' . $likes . ' likes</span>';
        }
        if ($canDel) {
            $html .= '<form method="post" action="' . url('photos/delete/' . $id) . '" style="display:inline;" onsubmit="return confirm(\'Delete this photo?\');">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<button type="submit" class="btn btn-sm btn-danger">Delete</button></form>';
        }
        $html .= '</div><hr />';

        if (!empty($client['id'])) {
            $html .= '<form method="post" action="' . url('photos/comment/' . $id) . '" style="display:flex;gap:8px;margin-bottom:14px;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<input type="text" name="body" required class="form-control" placeholder="Write a comment..." style="flex:1;" />'
                . '<button type="submit" class="btn btn-primary btn-sm">Comment</button></form>';
        }
        $cr = sql_query("SELECT c.*, a.fullname, a.username FROM jcow_ext_photo_comments c LEFT JOIN jcow_accounts a ON a.id=c.uid WHERE c.photo_id=? ORDER BY c.id ASC", [$id]);
        while ($c = sql_fetch_array($cr)) {
            $cn = $c['fullname'] ?: ($c['username'] ?: 'Member');
            $html .= '<div style="background:var(--fb-surface-2,#f0f2f5);border-radius:10px;padding:8px 12px;margin-bottom:8px;">'
                . '<strong>' . $this->esc($cn) . ':</strong> ' . nl2br($this->esc($c['body'])) . '</div>';
        }
        $html .= '</div>';
        c($html);
        section_close('Photo');
    }

    function like($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $exists = sql_counts(sql_query("SELECT 1 FROM jcow_ext_photo_likes WHERE photo_id=? AND uid=?", [$id, (int)$client['id']]));
            if ($exists) {
                sql_query("DELETE FROM jcow_ext_photo_likes WHERE photo_id=? AND uid=?", [$id, (int)$client['id']]);
            } else {
                sql_query("INSERT INTO jcow_ext_photo_likes (photo_id,uid,created) VALUES (?,?,?)", [$id, (int)$client['id'], time()]);
            }
        }
        redirect('photos/view/' . $id);
    }

    function comment($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $body = trim(mb_substr((string)($_POST['body'] ?? ''), 0, 2000));
            if ($body !== '') {
                sql_query("INSERT INTO jcow_ext_photo_comments (photo_id,uid,body,created) VALUES (?,?,?,?)", [$id, (int)$client['id'], $body, time()]);
            }
        }
        redirect('photos/view/' . $id);
    }

    function delete($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $r = sql_fetch_array(sql_query("SELECT uid, image_path FROM jcow_ext_photos WHERE id=?", [$id]));
            if ($r && ((int)$client['id'] === (int)$r['uid'] || allow_access(3))) {
                @unlink('/opt/jcow/' . ltrim($r['image_path'], '/'));
                sql_query("DELETE FROM jcow_ext_photo_likes WHERE photo_id=?", [$id]);
                sql_query("DELETE FROM jcow_ext_photo_comments WHERE photo_id=?", [$id]);
                sql_query("DELETE FROM jcow_ext_photos WHERE id=?", [$id]);
            }
        }
        redirect('photos');
    }
}
