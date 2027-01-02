<?php
class groups_hub {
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
        nav('Groups');
        set_title('Community Groups');
        $csrf = $this->csrf();
        $msg = '';

        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id'])) {
            if (!hash_equals($csrf, (string)($_POST['csrf'] ?? ''))) {
                $msg = '<div class="alert alert-danger">Security token expired.</div>';
            } else {
                $name = trim(mb_substr((string)($_POST['name'] ?? ''), 0, 100));
                $desc = trim(mb_substr((string)($_POST['description'] ?? ''), 0, 2000));
                $cat = trim(mb_substr((string)($_POST['category'] ?? 'General'), 0, 60)) ?: 'General';
                if ($name === '') {
                    $msg = '<div class="alert alert-warning">Enter a group name.</div>';
                } else {
                    sql_query("INSERT INTO jcow_ext_groups (owner_uid,name,description,category,created) VALUES (?,?,?,?,?)", [
                        (int)$client['id'], $name, $desc, $cat, time()
                    ]);
                    $gid = (int)sql_fetch_array(sql_query("SELECT LAST_INSERT_ID() AS id"))['id'];
                    if ($gid > 0) {
                        sql_query("INSERT IGNORE INTO jcow_ext_group_members (group_id,uid,joined) VALUES (?,?,?)", [$gid, (int)$client['id'], time()]);
                    }
                    $msg = '<div class="alert alert-success">Group "' . $this->esc($name) . '" created!</div>';
                }
            }
        }

        $html = $msg . '<div style="margin-bottom:12px;display:flex;gap:8px;">'
            . '<a class="pidroid-qbtn active" href="' . url('groups_hub') . '"><i class="fa fa-users"></i> Groups</a>'
            . '<a class="pidroid-qbtn" href="' . url('groups_hub/events') . '"><i class="fa fa-calendar"></i> Events</a></div>';

        if (!empty($client['id'])) {
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;"><h3 style="margin-top:0;"><i class="fa fa-plus-circle"></i> Create a Group</h3>'
                . '<form method="post" action="' . url('groups_hub') . '" style="display:flex;flex-direction:column;gap:8px;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<div style="display:flex;flex-wrap:wrap;gap:8px;">'
                . '<input type="text" name="name" required placeholder="Group name" class="form-control" style="flex:2 1 180px;min-width:0;width:100%;" />'
                . '<input type="text" name="category" placeholder="Category (e.g. Tech, Sports)" class="form-control" style="flex:1 1 140px;min-width:0;width:100%;" /></div>'
                . '<textarea name="description" rows="2" placeholder="What is this group about?" class="form-control"></textarea>'
                . '<div><button type="submit" class="btn btn-primary btn-sm">Create Group</button></div>'
                . '</form></div>';
        }

        $res = sql_query("SELECT g.*, (SELECT COUNT(*) FROM jcow_ext_group_members m WHERE m.group_id=g.id) AS members, "
            . "(SELECT COUNT(*) FROM jcow_ext_group_posts p WHERE p.group_id=g.id) AS posts "
            . "FROM jcow_ext_groups g ORDER BY g.id DESC LIMIT 100");
        $html .= '<div class="pidroid-card-grid">';
        $any = false;
        while ($g = sql_fetch_array($res)) {
            $any = true;
            $html .= '<a href="' . url('groups_hub/group/' . (int)$g['id']) . '" class="pidroid-card" style="text-decoration:none;color:inherit;">'
                . '<div style="font-size:16px;font-weight:700;margin-bottom:4px;">' . $this->esc($g['name']) . '</div>'
                . '<div class="sub" style="font-size:12px;margin-bottom:6px;">' . $this->esc($g['category']) . ' &middot; ' . (int)$g['members'] . ' members &middot; ' . (int)$g['posts'] . ' posts</div>'
                . '<div style="font-size:13px;opacity:.9;">' . $this->esc(mb_substr((string)$g['description'], 0, 120)) . '</div></a>';
        }
        $html .= '</div>';
        if (!$any) {
            $html .= '<div class="pidroid-card">No groups yet. Create the first community group!</div>';
        }
        c($html);
        section_close('Groups');
    }

    function group($id = 0) {
        global $client;
        $id = (int)$id;
        $csrf = $this->csrf();
        $g = sql_fetch_array(sql_query("SELECT * FROM jcow_ext_groups WHERE id=?", [$id]));
        if (!$g) {
            c('<div class="pidroid-card">Group not found. <a href="' . url('groups_hub') . '">All Groups</a></div>');
            section_close('Group');
            return;
        }
        $joined = false;
        if (!empty($client['id'])) {
            $joined = (bool)sql_counts(sql_query("SELECT 1 FROM jcow_ext_group_members WHERE group_id=? AND uid=?", [$id, (int)$client['id']]));
        }
        $members = (int)sql_fetch_array(sql_query("SELECT COUNT(*) AS n FROM jcow_ext_group_members WHERE group_id=?", [$id]))['n'];
        $canDel = !empty($client['id']) && ((int)$client['id'] === (int)$g['owner_uid'] || allow_access(3));

        $html = '<div class="pidroid-card" style="margin-bottom:14px;">'
            . '<div style="display:flex;justify-content:space-between;align-items:flex-start;flex-wrap:wrap;gap:10px;">'
            . '<div><h2 style="margin:0 0 4px;">' . $this->esc($g['name']) . '</h2>'
            . '<div class="sub">' . $this->esc($g['category']) . ' &middot; ' . $members . ' members</div>'
            . '<p style="margin-top:8px;">' . nl2br($this->esc($g['description'])) . '</p></div>'
            . '<div style="display:flex;gap:8px;flex-wrap:wrap;">';
        if (!empty($client['id'])) {
            $html .= '<form method="post" action="' . url('groups_hub/join/' . $id) . '" style="display:inline;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<button type="submit" class="btn btn-sm ' . ($joined ? 'btn-default' : 'btn-primary') . '">' . ($joined ? 'Leave Group' : 'Join Group') . '</button></form>';
        }
        if ($canDel) {
            $html .= '<form method="post" action="' . url('groups_hub/delete_group/' . $id) . '" style="display:inline;" onsubmit="return confirm(\'Delete this group and all its posts?\');">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<button type="submit" class="btn btn-sm btn-danger">Delete</button></form>';
        }
        $html .= '<a href="' . url('groups_hub') . '" class="btn btn-sm btn-default">All Groups</a></div></div></div>';

        if (!empty($client['id']) && $joined) {
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;">'
                . '<form method="post" action="' . url('groups_hub/post/' . $id) . '">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<textarea name="body" rows="3" required class="form-control" placeholder="Share something with the group..." style="margin-bottom:8px;"></textarea>'
                . '<button type="submit" class="btn btn-primary btn-sm">Post to Group</button></form></div>';
        }
        $pr = sql_query("SELECT p.*, a.fullname, a.username FROM jcow_ext_group_posts p LEFT JOIN jcow_accounts a ON a.id=p.uid WHERE p.group_id=? ORDER BY p.id DESC LIMIT 100", [$id]);
        $any = false;
        while ($p = sql_fetch_array($pr)) {
            $any = true;
            $pn = $p['fullname'] ?: ($p['username'] ?: 'Member');
            $html .= '<div class="pidroid-card" style="margin-bottom:10px;">'
                . '<strong>' . $this->esc($pn) . '</strong> <span class="sub" style="font-size:12px;">' . date('M j, g:i a', (int)$p['created']) . '</span>'
                . '<div style="margin-top:6px;">' . nl2br($this->esc($p['body'])) . '</div></div>';
        }
        if (!$any) {
            $html .= '<div class="pidroid-card">No posts in this group yet.</div>';
        }
        c($html);
        section_close($g['name']);
    }

    function join($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $exists = sql_counts(sql_query("SELECT 1 FROM jcow_ext_group_members WHERE group_id=? AND uid=?", [$id, (int)$client['id']]));
            if ($exists) {
                sql_query("DELETE FROM jcow_ext_group_members WHERE group_id=? AND uid=?", [$id, (int)$client['id']]);
            } else {
                sql_query("INSERT INTO jcow_ext_group_members (group_id,uid,joined) VALUES (?,?,?)", [$id, (int)$client['id'], time()]);
            }
        }
        redirect('groups_hub/group/' . $id);
    }

    function post($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $body = trim(mb_substr((string)($_POST['body'] ?? ''), 0, 10000));
            if ($body !== '') {
                sql_query("INSERT INTO jcow_ext_group_posts (group_id,uid,body,created) VALUES (?,?,?,?)", [$id, (int)$client['id'], $body, time()]);
            }
        }
        redirect('groups_hub/group/' . $id);
    }

    function delete_group($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $g = sql_fetch_array(sql_query("SELECT owner_uid FROM jcow_ext_groups WHERE id=?", [$id]));
            if ($g && ((int)$client['id'] === (int)$g['owner_uid'] || allow_access(3))) {
                sql_query("DELETE FROM jcow_ext_group_posts WHERE group_id=?", [$id]);
                sql_query("DELETE FROM jcow_ext_group_members WHERE group_id=?", [$id]);
                sql_query("DELETE FROM jcow_ext_groups WHERE id=?", [$id]);
            }
        }
        redirect('groups_hub');
    }

    function events() {
        global $client;
        nav('Events');
        set_title('Community Events');
        $csrf = $this->csrf();
        $msg = '';

        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id'])) {
            if (!hash_equals($csrf, (string)($_POST['csrf'] ?? ''))) {
                $msg = '<div class="alert alert-danger">Security token expired.</div>';
            } else {
                $title = trim(mb_substr((string)($_POST['title'] ?? ''), 0, 140));
                $desc = trim(mb_substr((string)($_POST['description'] ?? ''), 0, 2000));
                $loc = trim(mb_substr((string)($_POST['location'] ?? ''), 0, 160));
                $etime = trim(mb_substr((string)($_POST['event_time'] ?? ''), 0, 40));
                if ($title === '') {
                    $msg = '<div class="alert alert-warning">Enter an event title.</div>';
                } else {
                    sql_query("INSERT INTO jcow_ext_events (owner_uid,title,description,location,event_time,created) VALUES (?,?,?,?,?,?)", [
                        (int)$client['id'], $title, $desc, $loc, $etime, time()
                    ]);
                    $msg = '<div class="alert alert-success">Event created!</div>';
                }
            }
        }

        $html = $msg . '<div style="margin-bottom:12px;display:flex;gap:8px;">'
            . '<a class="pidroid-qbtn" href="' . url('groups_hub') . '"><i class="fa fa-users"></i> Groups</a>'
            . '<a class="pidroid-qbtn active" href="' . url('groups_hub/events') . '"><i class="fa fa-calendar"></i> Events</a></div>';

        if (!empty($client['id'])) {
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;"><h3 style="margin-top:0;"><i class="fa fa-calendar-plus-o"></i> Create an Event</h3>'
                . '<form method="post" action="' . url('groups_hub/events') . '" style="display:flex;flex-direction:column;gap:8px;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<input type="text" name="title" required placeholder="Event title" class="form-control" />'
                . '<div style="display:flex;flex-wrap:wrap;gap:8px;">'
                . '<input type="text" name="location" placeholder="Location or online link" class="form-control" style="flex:2 1 180px;min-width:0;width:100%;" />'
                . '<input type="datetime-local" name="event_time" class="form-control" style="flex:1 1 160px;min-width:0;width:100%;" /></div>'
                . '<textarea name="description" rows="2" placeholder="Event details..." class="form-control"></textarea>'
                . '<div><button type="submit" class="btn btn-primary btn-sm">Create Event</button></div>'
                . '</form></div>';
        }

        $er = sql_query("SELECT e.*, a.fullname, a.username, "
            . "(SELECT COUNT(*) FROM jcow_ext_event_rsvps r WHERE r.event_id=e.id AND r.status='going') AS going_cnt, "
            . "(SELECT COUNT(*) FROM jcow_ext_event_rsvps r WHERE r.event_id=e.id AND r.status='interested') AS int_cnt "
            . "FROM jcow_ext_events e LEFT JOIN jcow_accounts a ON a.id=e.owner_uid ORDER BY e.id DESC LIMIT 100");
        $any = false;
        while ($e = sql_fetch_array($er)) {
            $any = true;
            $eid = (int)$e['id'];
            $myStatus = '';
            if (!empty($client['id'])) {
                $mr = sql_fetch_array(sql_query("SELECT status FROM jcow_ext_event_rsvps WHERE event_id=? AND uid=?", [$eid, (int)$client['id']]));
                $myStatus = $mr['status'] ?? '';
            }
            $html .= '<div class="pidroid-card" style="margin-bottom:12px;">'
                . '<h3 style="margin:0 0 4px;">' . $this->esc($e['title']) . '</h3>'
                . '<div class="sub" style="margin-bottom:6px;">'
                . ($e['event_time'] ? '<i class="fa fa-clock-o"></i> ' . $this->esc(str_replace('T', ' ', $e['event_time'])) . ' &middot; ' : '')
                . ($e['location'] ? '<i class="fa fa-map-marker"></i> ' . $this->esc($e['location']) . ' &middot; ' : '')
                . (int)$e['going_cnt'] . ' Going &middot; ' . (int)$e['int_cnt'] . ' Interested</div>'
                . '<p>' . nl2br($this->esc($e['description'])) . '</p>';
            if (!empty($client['id'])) {
                $html .= '<form method="post" action="' . url('groups_hub/rsvp/' . $eid) . '" style="display:flex;gap:6px;flex-wrap:wrap;">'
                    . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                    . '<button type="submit" name="status" value="going" class="btn btn-xs ' . ($myStatus === 'going' ? 'btn-primary' : 'btn-default') . '">Going</button>'
                    . '<button type="submit" name="status" value="interested" class="btn btn-xs ' . ($myStatus === 'interested' ? 'btn-primary' : 'btn-default') . '">Interested</button>'
                    . '<button type="submit" name="status" value="cant" class="btn btn-xs ' . ($myStatus === 'cant' ? 'btn-primary' : 'btn-default') . '">Can\'t go</button>'
                    . '</form>';
            }
            $html .= '</div>';
        }
        if (!$any) {
            $html .= '<div class="pidroid-card">No events scheduled yet.</div>';
        }
        c($html);
        section_close('Events');
    }

    function rsvp($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $st = (string)($_POST['status'] ?? 'going');
            if (!in_array($st, ['going', 'interested', 'cant'], true)) {
                $st = 'going';
            }
            sql_query("INSERT INTO jcow_ext_event_rsvps (event_id,uid,status) VALUES (?,?,?) ON DUPLICATE KEY UPDATE status=VALUES(status)", [$id, (int)$client['id'], $st]);
        }
        redirect('groups_hub/events');
    }
}
