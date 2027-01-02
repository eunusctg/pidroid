<?php
class saved {
    private function csrf() {
        if (empty($_SESSION['pidroid_csrf'])) {
            $_SESSION['pidroid_csrf'] = bin2hex(random_bytes(16));
        }
        return $_SESSION['pidroid_csrf'];
    }

    private function esc($s) {
        return htmlspecialchars((string)$s, ENT_QUOTES, 'UTF-8');
    }

    function ids() {
        global $client;
        $ids = [];
        if (!empty($client['id'])) {
            $res = sql_query("SELECT story_id FROM jcow_ext_saved WHERE uid=?", [(int)$client['id']]);
            while ($r = sql_fetch_array($res)) {
                $ids[] = (int)$r['story_id'];
            }
        }
        while (ob_get_level() > 0) ob_end_clean();
        header('Content-Type: application/json; charset=utf-8');
        echo json_encode(['ids' => $ids]);
        exit;
    }

    function toggle() {
        global $client;
        while (ob_get_level() > 0) ob_end_clean();
        header('Content-Type: application/json; charset=utf-8');
        if ($_SERVER['REQUEST_METHOD'] !== 'POST' || empty($client['id']) || !hash_equals($this->csrf(), (string)($_POST['csrf'] ?? ''))) {
            http_response_code(403);
            echo json_encode(['ok' => false]);
            exit;
        }
        $sid = (int)($_POST['story_id'] ?? 0);
        if ($sid <= 0) {
            echo json_encode(['ok' => false]);
            exit;
        }
        $exists = sql_counts(sql_query("SELECT 1 FROM jcow_ext_saved WHERE uid=? AND story_id=?", [(int)$client['id'], $sid]));
        if ($exists) {
            sql_query("DELETE FROM jcow_ext_saved WHERE uid=? AND story_id=?", [(int)$client['id'], $sid]);
            echo json_encode(['ok' => true, 'saved' => false]);
        } else {
            sql_query("INSERT INTO jcow_ext_saved (uid,story_id,created) VALUES (?,?,?)", [(int)$client['id'], $sid, time()]);
            echo json_encode(['ok' => true, 'saved' => true]);
        }
        exit;
    }

    function index() {
        global $client;
        nav('Saved');
        set_title('Saved Posts');
        if (empty($client['id'])) {
            c('<div class="pidroid-card">Sign in to view your saved posts.</div>');
            section_close('Saved');
            return;
        }
        $csrf = $this->csrf();
        if ($_SERVER['REQUEST_METHOD'] === 'POST' && hash_equals($csrf, (string)($_POST['csrf'] ?? ''))) {
            $sid = (int)($_POST['story_id'] ?? 0);
            if ($sid > 0) {
                sql_query("DELETE FROM jcow_ext_saved WHERE uid=? AND story_id=?", [(int)$client['id'], $sid]);
            }
        }
        $res = sql_query("SELECT sv.story_id, sv.created AS saved_at, s.title, s.description, s.content, s.uid, a.fullname, a.username "
            . "FROM jcow_ext_saved sv LEFT JOIN jcow_stories s ON s.id=sv.story_id LEFT JOIN jcow_accounts a ON a.id=s.uid "
            . "WHERE sv.uid=? ORDER BY sv.created DESC LIMIT 100", [(int)$client['id']]);
        $html = '';
        $any = false;
        while ($r = sql_fetch_array($res)) {
            $any = true;
            $sid = (int)$r['story_id'];
            $author = $r['fullname'] ?: ($r['username'] ?: 'Member');
            $snippet = strip_tags((string)($r['content'] ?: $r['description']));
            $html .= '<div class="pidroid-card" style="margin-bottom:12px;">'
                . '<div style="display:flex;justify-content:space-between;align-items:flex-start;gap:10px;">'
                . '<div><strong>' . $this->esc($r['title'] ?: ('Post #' . $sid)) . '</strong>'
                . '<div class="sub" style="font-size:12px;">By ' . $this->esc($author) . ' &middot; Saved ' . date('M j, Y', (int)$r['saved_at']) . '</div></div>'
                . '<form method="post" action="' . url('saved') . '" style="display:inline;">'
                . '<input type="hidden" name="csrf" value="' . $this->esc($csrf) . '" />'
                . '<input type="hidden" name="story_id" value="' . $sid . '" />'
                . '<button type="submit" class="btn btn-xs btn-default">Remove</button></form></div>'
                . ($snippet !== '' ? '<p style="margin-top:8px;">' . $this->esc(mb_substr($snippet, 0, 260)) . '</p>' : '')
                . '<a href="' . url('feed/view/' . $sid) . '" class="btn btn-xs btn-primary">Open Post</a>'
                . '</div>';
        }
        if (!$any) {
            $html .= '<div class="pidroid-card">No saved posts yet. Click <strong>Save</strong> under any post in the feed to bookmark it here.</div>';
        }
        c($html);
        section_close('Saved Posts');
    }
}
