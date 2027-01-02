<?php
class polls {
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
        nav('Polls');
        set_title('Community Polls');
        $csrf = $this->csrf();
        $msg = '';

        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id'])) {
            if (!hash_equals($csrf, (string)($_POST['csrf'] ?? ''))) {
                $msg = '<div class="alert alert-danger">Security token expired.</div>';
            } else {
                $q = trim(mb_substr((string)($_POST['question'] ?? ''), 0, 240));
                $rawOpts = preg_split('/\r\n|\r|\n/', (string)($_POST['options'] ?? ''));
                $opts = [];
                foreach ($rawOpts as $o) {
                    $o = trim(mb_substr($o, 0, 120));
                    if ($o !== '' && count($opts) < 8) $opts[] = $o;
                }
                if ($q === '' || count($opts) < 2) {
                    $msg = '<div class="alert alert-warning">Enter a question and at least 2 options (one per line).</div>';
                } else {
                    sql_query("INSERT INTO jcow_ext_polls (uid,question,created) VALUES (?,?,?)", [(int)$client['id'], $q, time()]);
                    $pid = (int)sql_fetch_array(sql_query("SELECT LAST_INSERT_ID() AS id"))['id'];
                    if ($pid > 0) {
                        foreach ($opts as $o) {
                            sql_query("INSERT INTO jcow_ext_poll_options (poll_id,label) VALUES (?,?)", [$pid, $o]);
                        }
                    }
                    $msg = '<div class="alert alert-success">Poll published!</div>';
                }
            }
        }

        $html = $msg;
        if (!empty($client['id'])) {
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;"><h3 style="margin-top:0;"><i class="fa fa-bar-chart"></i> Create a Poll</h3>'
                . '<form method="post" action="' . url('polls') . '" style="display:flex;flex-direction:column;gap:8px;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<input type="text" name="question" required placeholder="Ask your community a question..." class="form-control" />'
                . '<textarea name="options" rows="4" required placeholder="Option 1&#10;Option 2&#10;Option 3" class="form-control"></textarea>'
                . '<div><button type="submit" class="btn btn-primary btn-sm fb-anim-btn">Publish Poll</button></div>'
                . '</form></div>';
        }

        $pr = sql_query("SELECT p.*, a.fullname, a.username FROM jcow_ext_polls p LEFT JOIN jcow_accounts a ON a.id=p.uid ORDER BY p.id DESC LIMIT 50");
        $any = false;
        while ($p = sql_fetch_array($pr)) {
            $any = true;
            $pid = (int)$p['id'];
            $author = $p['fullname'] ?: ($p['username'] ?: 'Member');
            $total = (int)sql_fetch_array(sql_query("SELECT COUNT(*) AS n FROM jcow_ext_poll_votes WHERE poll_id=?", [$pid]))['n'];
            $myOpt = 0;
            if (!empty($client['id'])) {
                $mv = sql_fetch_array(sql_query("SELECT option_id FROM jcow_ext_poll_votes WHERE poll_id=? AND uid=?", [$pid, (int)$client['id']]));
                $myOpt = (int)($mv['option_id'] ?? 0);
            }
            $canDel = !empty($client['id']) && ((int)$client['id'] === (int)$p['uid'] || allow_access(3));
            $html .= '<div class="pidroid-card" style="margin-bottom:14px;">'
                . '<div style="display:flex;justify-content:space-between;align-items:flex-start;gap:8px;">'
                . '<div><h3 style="margin:0 0 4px;">' . $this->esc($p['question']) . '</h3>'
                . '<div class="sub" style="font-size:12px;">By ' . $this->esc($author) . ' &middot; ' . $total . ' votes</div></div>';
            if ($canDel) {
                $html .= '<form method="post" action="' . url('polls/delete/' . $pid) . '" onsubmit="return confirm(\'Delete this poll?\');">'
                    . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                    . '<button type="submit" class="btn btn-xs btn-danger">Delete</button></form>';
            }
            $html .= '</div><div style="margin-top:10px;display:flex;flex-direction:column;gap:8px;">';
            $or = sql_query("SELECT o.*, (SELECT COUNT(*) FROM jcow_ext_poll_votes v WHERE v.option_id=o.id) AS votes FROM jcow_ext_poll_options o WHERE o.poll_id=? ORDER BY o.id ASC", [$pid]);
            while ($o = sql_fetch_array($or)) {
                $oid = (int)$o['id'];
                $votes = (int)$o['votes'];
                $pct = $total > 0 ? round(($votes / $total) * 100) : 0;
                $picked = ($oid === $myOpt);
                $bar = '<div style="position:relative;overflow:hidden;border-radius:10px;border:1px solid ' . ($picked ? 'var(--fb-primary,#1877f2)' : 'var(--fb-border,#e4e6eb)') . ';background:var(--fb-surface-2,#f0f2f5);padding:8px 12px;">'
                    . '<div style="position:absolute;left:0;top:0;bottom:0;width:' . $pct . '%;background:var(--fb-primary-soft,rgba(24,119,242,.15));transition:width .4s ease;"></div>'
                    . '<div style="position:relative;z-index:1;display:flex;justify-content:space-between;align-items:center;gap:8px;">'
                    . '<span>' . ($picked ? '<i class="fa fa-check-circle" style="color:var(--fb-primary,#1877f2);"></i> ' : '') . $this->esc($o['label']) . '</span>'
                    . '<strong>' . $pct . '% (' . $votes . ')</strong></div></div>';
                if (!empty($client['id'])) {
                    $html .= '<form method="post" action="' . url('polls/vote/' . $pid) . '" style="margin:0;">'
                        . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                        . '<input type="hidden" name="option_id" value="' . $oid . '" />'
                        . '<button type="submit" style="width:100%;text-align:left;padding:0;border:0;background:transparent;cursor:pointer;color:inherit;">' . $bar . '</button></form>';
                } else {
                    $html .= $bar;
                }
            }
            $html .= '</div></div>';
        }
        if (!$any) {
            $html .= '<div class="pidroid-card">No polls yet. Create your first poll above!</div>';
        }
        c($html);
        section_close('Polls');
    }

    function vote($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $oid = (int)($_POST['option_id'] ?? 0);
            $valid = sql_counts(sql_query("SELECT 1 FROM jcow_ext_poll_options WHERE id=? AND poll_id=?", [$oid, $id]));
            if ($valid) {
                sql_query("INSERT INTO jcow_ext_poll_votes (poll_id,uid,option_id) VALUES (?,?,?) ON DUPLICATE KEY UPDATE option_id=VALUES(option_id)", [$id, (int)$client['id'], $oid]);
            }
        }
        redirect('polls');
    }

    function delete($id = 0) {
        global $client;
        $id = (int)$id;
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && !empty($client['id']) && hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            $p = sql_fetch_array(sql_query("SELECT uid FROM jcow_ext_polls WHERE id=?", [$id]));
            if ($p && ((int)$client['id'] === (int)$p['uid'] || allow_access(3))) {
                sql_query("DELETE FROM jcow_ext_poll_votes WHERE poll_id=?", [$id]);
                sql_query("DELETE FROM jcow_ext_poll_options WHERE poll_id=?", [$id]);
                sql_query("DELETE FROM jcow_ext_polls WHERE id=?", [$id]);
            }
        }
        redirect('polls');
    }
}
