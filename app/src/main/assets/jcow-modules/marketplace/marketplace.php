<?php
class marketplace {
    private function csrf() {
        if (empty($_SESSION['pidroid_csrf'])) {
            $_SESSION['pidroid_csrf'] = bin2hex(random_bytes(16));
        }
        return $_SESSION['pidroid_csrf'];
    }

    private function esc($s) {
        return htmlspecialchars((string)$s, ENT_QUOTES, 'UTF-8');
    }

    private function cats() {
        return ['Electronics', 'Home', 'Vehicles', 'Clothing', 'Services', 'Other'];
    }

    function index() {
        global $client;
        nav('Marketplace');
        set_title('Marketplace');
        $csrf = $this->csrf();
        $msg = '';

        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id'])) {
            if (!hash_equals($csrf, (string)($_POST['csrf'] ?? ''))) {
                $msg = '<div class="alert alert-danger">Security token expired.</div>';
            } else {
                $title = trim(mb_substr((string)($_POST['title'] ?? ''), 0, 140));
                $price = trim(mb_substr((string)($_POST['price'] ?? ''), 0, 40));
                $cat = (string)($_POST['category'] ?? 'Other');
                if (!in_array($cat, $this->cats(), true)) $cat = 'Other';
                $cond = (string)($_POST['item_cond'] ?? 'Used');
                if (!in_array($cond, ['New', 'Like New', 'Used'], true)) $cond = 'Used';
                $loc = trim(mb_substr((string)($_POST['location'] ?? ''), 0, 100));
                $desc = trim(mb_substr((string)($_POST['description'] ?? ''), 0, 2000));
                $contact = trim(mb_substr((string)($_POST['contact'] ?? ''), 0, 140));
                $img = '';
                if (!empty($_FILES['photo']) && is_uploaded_file($_FILES['photo']['tmp_name']) && (int)$_FILES['photo']['size'] <= 15 * 1024 * 1024) {
                    $info = @getimagesize($_FILES['photo']['tmp_name']);
                    $map = ['image/jpeg' => 'jpg', 'image/png' => 'png', 'image/gif' => 'gif', 'image/webp' => 'webp'];
                    if ($info && !empty($info['mime']) && isset($map[$info['mime']])) {
                        @mkdir('/opt/jcow/uploads/market', 0755, true);
                        $fn = bin2hex(random_bytes(12)) . '.' . $map[$info['mime']];
                        if (@move_uploaded_file($_FILES['photo']['tmp_name'], '/opt/jcow/uploads/market/' . $fn)) {
                            $img = 'uploads/market/' . $fn;
                        }
                    }
                }
                if ($title === '') {
                    $msg = '<div class="alert alert-warning">Enter a listing title.</div>';
                } else {
                    sql_query("INSERT INTO jcow_ext_market (uid,title,price,category,item_cond,location,description,contact,image_path,created) VALUES (?,?,?,?,?,?,?,?,?,?)", [
                        (int)$client['id'], $title, $price, $cat, $cond, $loc, $desc, $contact, $img, time()
                    ]);
                    $msg = '<div class="alert alert-success">Listing published!</div>';
                }
            }
        }

        $html = $msg;
        if (!empty($client['id'])) {
            $catOpts = '';
            foreach ($this->cats() as $c) $catOpts .= '<option value="' . $c . '">' . $c . '</option>';
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;"><h3 style="margin-top:0;"><i class="fa fa-shopping-bag"></i> List an Item</h3>'
                . '<form method="post" enctype="multipart/form-data" action="' . url('marketplace') . '" style="display:flex;flex-direction:column;gap:8px;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:8px;">'
                . '<input type="text" name="title" required placeholder="What are you selling?" class="form-control" />'
                . '<input type="text" name="price" placeholder="Price (e.g. $50 or Free)" class="form-control" />'
                . '<select name="category" class="form-control">' . $catOpts . '</select>'
                . '<select name="item_cond" class="form-control"><option>New</option><option>Like New</option><option selected>Used</option></select>'
                . '</div>'
                . '<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(180px,1fr));gap:8px;">'
                . '<input type="text" name="location" placeholder="Location" class="form-control" />'
                . '<input type="text" name="contact" placeholder="Contact (email / phone / handle)" class="form-control" />'
                . '<input type="file" name="photo" accept="image/jpeg,image/png,image/gif,image/webp" />'
                . '</div>'
                . '<textarea name="description" rows="2" placeholder="Describe your item..." class="form-control"></textarea>'
                . '<div><button type="submit" class="btn btn-primary btn-sm fb-anim-btn">Publish Listing</button></div>'
                . '</form></div>';
        }

        $filterCat = trim((string)($_GET['cat'] ?? ''));
        $search = trim((string)($_GET['q'] ?? ''));
        $html .= '<div style="display:flex;flex-wrap:wrap;gap:6px;margin-bottom:12px;align-items:center;">'
            . '<a class="pidroid-qbtn' . ($filterCat === '' ? ' active' : '') . '" href="' . url('marketplace') . '">All</a>';
        foreach ($this->cats() as $c) {
            $html .= '<a class="pidroid-qbtn' . ($filterCat === $c ? ' active' : '') . '" href="' . url('marketplace') . '&cat=' . rawurlencode($c) . '">' . $c . '</a>';
        }
        $html .= '<form method="get" action="' . uhome() . '/index.php" style="display:flex;gap:4px;margin-left:auto;">'
            . '<input type="hidden" name="p" value="marketplace" />'
            . '<input type="text" name="q" value="' . $this->esc($search) . '" placeholder="Search..." class="form-control" style="flex:1 1 130px;min-width:0;max-width:220px;" />'
            . '<button type="submit" class="btn btn-default btn-sm"><i class="fa fa-search"></i></button></form></div>';

        $where = [];
        $params = [];
        if ($filterCat !== '' && in_array($filterCat, $this->cats(), true)) {
            $where[] = 'm.category=?';
            $params[] = $filterCat;
        }
        if ($search !== '') {
            $where[] = '(m.title LIKE ? OR m.description LIKE ?)';
            $params[] = '%' . $search . '%';
            $params[] = '%' . $search . '%';
        }
        $sqlWhere = $where ? ('WHERE ' . implode(' AND ', $where)) : '';
        $res = sql_query("SELECT m.*, a.fullname, a.username FROM jcow_ext_market m LEFT JOIN jcow_accounts a ON a.id=m.uid $sqlWhere ORDER BY m.id DESC LIMIT 100", $params);
        $html .= '<div class="pidroid-card-grid">';
        $any = false;
        while ($m = sql_fetch_array($res)) {
            $any = true;
            $mid = (int)$m['id'];
            $author = $m['fullname'] ?: ($m['username'] ?: 'Member');
            $isSold = ($m['status'] === 'sold');
            $canEdit = !empty($client['id']) && ((int)$client['id'] === (int)$m['uid'] || allow_access(3));
            $imgHtml = $m['image_path']
                ? '<div style="height:170px;background-image:url(\'' . $this->esc(uhome() . '/' . ltrim($m['image_path'], '/')) . '\');background-size:cover;background-position:center;border-radius:10px;margin-bottom:8px;"></div>'
                : '';
            $html .= '<div class="pidroid-card" style="opacity:' . ($isSold ? '0.68' : '1') . ';">'
                . $imgHtml
                . '<div style="display:flex;justify-content:space-between;align-items:center;gap:6px;">'
                . '<strong style="font-size:17px;color:var(--fb-primary,#1877f2);">' . $this->esc($m['price'] ?: 'Contact') . '</strong>'
                . ($isSold ? '<span class="label label-default">SOLD</span>' : '<span class="label label-success">' . $this->esc($m['item_cond']) . '</span>')
                . '</div>'
                . '<div style="font-weight:700;margin:4px 0;">' . $this->esc($m['title']) . '</div>'
                . '<div class="sub" style="font-size:12px;margin-bottom:6px;">' . $this->esc($m['category']) . ($m['location'] ? ' &middot; ' . $this->esc($m['location']) : '') . ' &middot; ' . $this->esc($author) . '</div>'
                . ($m['description'] !== '' ? '<p style="font-size:13px;margin-bottom:6px;">' . nl2br($this->esc(mb_substr((string)$m['description'], 0, 200))) . '</p>' : '')
                . ($m['contact'] !== '' ? '<div style="font-size:12px;margin-bottom:8px;"><strong>Contact:</strong> ' . $this->esc($m['contact']) . '</div>' : '');
            if ($canEdit) {
                $html .= '<div style="display:flex;gap:6px;flex-wrap:wrap;">'
                    . '<form method="post" action="' . url('marketplace/toggle/' . $mid) . '" style="display:inline;">'
                    . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                    . '<button type="submit" class="btn btn-xs btn-default">' . ($isSold ? 'Mark Available' : 'Mark Sold') . '</button></form>'
                    . '<form method="post" action="' . url('marketplace/delete/' . $mid) . '" style="display:inline;" onsubmit="return confirm(\'Delete listing?\');">'
                    . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                    . '<button type="submit" class="btn btn-xs btn-danger">Delete</button></form></div>';
            }
            $html .= '</div>';
        }
        $html .= '</div>';
        if (!$any) {
            $html .= '<div class="pidroid-card">No listings found. Be the first to post an item!</div>';
        }
        c($html);
        section_close('Marketplace');
    }

    function toggle($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $m = sql_fetch_array(sql_query("SELECT uid, status FROM jcow_ext_market WHERE id=?", [$id]));
            if ($m && ((int)$client['id'] === (int)$m['uid'] || allow_access(3))) {
                $next = ($m['status'] === 'sold') ? 'available' : 'sold';
                sql_query("UPDATE jcow_ext_market SET status=? WHERE id=?", [$next, $id]);
            }
        }
        redirect('marketplace');
    }

    function delete($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $m = sql_fetch_array(sql_query("SELECT uid, image_path FROM jcow_ext_market WHERE id=?", [$id]));
            if ($m && ((int)$client['id'] === (int)$m['uid'] || allow_access(3))) {
                if ($m['image_path']) @unlink('/opt/jcow/' . ltrim($m['image_path'], '/'));
                sql_query("DELETE FROM jcow_ext_market WHERE id=?", [$id]);
            }
        }
        redirect('marketplace');
    }
}
