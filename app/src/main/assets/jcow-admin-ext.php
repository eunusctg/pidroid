<?php
if (!defined('PIDROID_ADMIN_EXT')) {
    http_response_code(403);
    exit('Forbidden');
}

function pidroid_h($s) {
    return htmlspecialchars((string)$s, ENT_QUOTES, 'UTF-8');
}

function pidroid_csrf_token() {
    if (empty($_SESSION['pidroid_csrf']) || !is_string($_SESSION['pidroid_csrf'])) {
        $_SESSION['pidroid_csrf'] = bin2hex(random_bytes(16));
    }
    return $_SESSION['pidroid_csrf'];
}

function pidroid_check_csrf() {
    $tok = (string)($_POST['pidroid_csrf'] ?? '');
    $exp = (string)($_SESSION['pidroid_csrf'] ?? '');
    return $exp !== '' && hash_equals($exp, $tok);
}

function pidroid_flash_set($type, $msg) {
    $_SESSION['pidroid_flash'] = ['type' => $type, 'msg' => (string)$msg];
}

function pidroid_flash_html() {
    if (empty($_SESSION['pidroid_flash']) || !is_array($_SESSION['pidroid_flash'])) {
        return '';
    }
    $f = $_SESSION['pidroid_flash'];
    unset($_SESSION['pidroid_flash']);
    $cls = ($f['type'] === 'err') ? 'alert-danger' : (($f['type'] === 'warn') ? 'alert-warning' : 'alert-success');
    return '<div class="alert ' . $cls . '" style="margin:10px 0;padding:10px 14px;border-radius:4px;">' . pidroid_h($f['msg']) . '</div>';
}

function pidroid_base_root() {
    return realpath('/opt/jcow') ?: '/opt/jcow';
}

function pidroid_data_root() {
    return realpath('/var/lib/jcow') ?: '/var/lib/jcow';
}

function pidroid_is_secret_name($name) {
    $n = strtolower(basename((string)$name));
    return $n === '.admin-password' || $n === '.homedroid-password' || $n === '.homedroid-build';
}

function pidroid_norm_rel($rel) {
    $rel = str_replace('\\', '/', trim((string)$rel));
    $rel = ltrim($rel, '/');
    if ($rel === '' || $rel === '.') {
        return '';
    }
    if (strpos($rel, "\0") !== false) {
        return null;
    }
    $parts = [];
    foreach (explode('/', $rel) as $seg) {
        if ($seg === '' || $seg === '.') {
            continue;
        }
        if ($seg === '..') {
            return null;
        }
        $parts[] = $seg;
    }
    return implode('/', $parts);
}

function pidroid_inside_allowed($realPath) {
    $realPath = (string)$realPath;
    if ($realPath === '') {
        return false;
    }
    $base = rtrim(pidroid_base_root(), '/') . '/';
    $data = rtrim(pidroid_data_root(), '/') . '/';
    return $realPath === rtrim($base, '/')
        || str_starts_with($realPath, $base)
        || str_starts_with($realPath, $data);
}

function pidroid_resolve_existing($rel) {
    $norm = pidroid_norm_rel($rel);
    if ($norm === null) {
        return null;
    }
    if ($norm !== '' && pidroid_is_secret_name($norm)) {
        return null;
    }
    $base = pidroid_base_root();
    $full = $norm === '' ? $base : ($base . '/' . $norm);
    $real = realpath($full);
    if ($real === false || !pidroid_inside_allowed($real)) {
        return null;
    }
    if (pidroid_is_secret_name($real)) {
        return null;
    }
    return ['rel' => $norm, 'full' => $full, 'real' => $real];
}

function pidroid_resolve_new($dirRel, $name) {
    $dir = pidroid_resolve_existing($dirRel);
    if (!$dir || !is_dir($dir['real'])) {
        return null;
    }
    $name = trim((string)$name);
    if ($name === '' || $name === '.' || $name === '..'
        || strpbrk($name, "/\\\0") !== false
        || pidroid_is_secret_name($name)) {
        return null;
    }
    $rel = $dir['rel'] === '' ? $name : ($dir['rel'] . '/' . $name);
    $full = $dir['full'] . '/' . $name;
    $real = $dir['real'] . '/' . $name;
    return ['rel' => $rel, 'full' => $full, 'real' => $real, 'parent_real' => $dir['real']];
}

function pidroid_safe_slug($name) {
    $s = strtolower(trim((string)$name));
    $s = preg_replace('/[^a-z0-9_-]+/', '_', $s);
    $s = trim((string)$s, '_-');
    return $s;
}

function pidroid_backup_file($fullPath, $label) {
    if (!is_file($fullPath)) {
        return;
    }
    $bdir = pidroid_data_root() . '/backups';
    if (!is_dir($bdir)) {
        @mkdir($bdir, 0700, true);
    }
    $safe = preg_replace('/[^a-zA-Z0-9._-]+/', '_', ltrim((string)$label, '/'));
    $dest = $bdir . '/' . date('Ymd_His') . '_' . substr(md5($label . microtime(true)), 0, 6) . '_' . $safe;
    @copy($fullPath, $dest);
    @chmod($dest, 0600);
}

function pidroid_backup_dir($dirPath, $label) {
    if (!is_dir($dirPath) || !class_exists('ZipArchive')) {
        return;
    }
    $bdir = pidroid_data_root() . '/backups';
    if (!is_dir($bdir)) {
        @mkdir($bdir, 0700, true);
    }
    $safe = preg_replace('/[^a-zA-Z0-9._-]+/', '_', (string)$label);
    $dest = $bdir . '/' . date('Ymd_His') . '_' . $safe . '.zip';
    $zip = new ZipArchive();
    if ($zip->open($dest, ZipArchive::CREATE | ZipArchive::OVERWRITE) === true) {
        pidroid_zip_add_dir($zip, $dirPath, basename($dirPath));
        $zip->close();
        @chmod($dest, 0600);
    }
}

function pidroid_rrmdir($path) {
    if (!file_exists($path) && !is_link($path)) {
        return true;
    }
    if (is_link($path) || !is_dir($path)) {
        return @unlink($path);
    }
    $items = @scandir($path);
    if ($items === false) {
        return false;
    }
    foreach ($items as $item) {
        if ($item === '.' || $item === '..') {
            continue;
        }
        if (!pidroid_rrmdir($path . '/' . $item)) {
            return false;
        }
    }
    return @rmdir($path);
}

function pidroid_move_tree($src, $dst) {
    if (@rename($src, $dst)) {
        return true;
    }
    if (is_dir($src)) {
        if (!is_dir($dst) && !@mkdir($dst, 0755, true)) {
            return false;
        }
        $items = @scandir($src);
        if ($items === false) {
            return false;
        }
        foreach ($items as $it) {
            if ($it === '.' || $it === '..') {
                continue;
            }
            if (!pidroid_move_tree($src . '/' . $it, $dst . '/' . $it)) {
                return false;
            }
        }
        return @rmdir($src);
    }
    $ok = @copy($src, $dst);
    if ($ok) {
        @unlink($src);
    }
    return $ok;
}

function pidroid_redirect_to($url) {
    while (ob_get_level() > 0) {
        ob_end_clean();
    }
    header('Location: ' . $url);
    exit;
}

function pidroid_zip_add_dir(ZipArchive $zip, $dirPath, $prefix = '') {
    $realRoot = realpath($dirPath);
    if ($realRoot === false) {
        return;
    }
    $it = new RecursiveIteratorIterator(
        new RecursiveDirectoryIterator($realRoot, FilesystemIterator::SKIP_DOTS),
        RecursiveIteratorIterator::SELF_FIRST
    );
    foreach ($it as $item) {
        if ($item->isLink()) {
            continue;
        }
        $sub = substr($item->getPathname(), strlen($realRoot) + 1);
        $sub = str_replace('\\', '/', $sub);
        if (pidroid_is_secret_name($sub)) {
            continue;
        }
        $entryName = $prefix !== '' ? ($prefix . '/' . $sub) : $sub;
        if ($item->isDir()) {
            $zip->addEmptyDir($entryName);
        } elseif ($item->isFile()) {
            $zip->addFile($item->getPathname(), $entryName);
        }
    }
}

function pidroid_stream_zip_dir($dirPath, $downloadName) {
    if (!class_exists('ZipArchive')) {
        pidroid_flash_set('err', 'PHP zip extension is not available.');
        redirect('admin/plugins');
        return;
    }
    $tmp = tempnam(sys_get_temp_dir(), 'jcowzip_');
    $zip = new ZipArchive();
    if ($zip->open($tmp, ZipArchive::CREATE | ZipArchive::OVERWRITE) !== true) {
        @unlink($tmp);
        pidroid_flash_set('err', 'Could not create zip archive.');
        redirect('admin/plugins');
        return;
    }
    $folder = preg_replace('/[^a-zA-Z0-9._-]+/', '_', basename($dirPath));
    pidroid_zip_add_dir($zip, $dirPath, $folder);
    $zip->close();
    while (ob_get_level() > 0) {
        ob_end_clean();
    }
    header('Content-Type: application/zip');
    header('Content-Disposition: attachment; filename="' . $downloadName . '"');
    header('Content-Length: ' . (string)filesize($tmp));
    header('X-Content-Type-Options: nosniff');
    readfile($tmp);
    @unlink($tmp);
    exit;
}

function pidroid_safe_extract_zip($zipPath, $destDir, $stripTop = '') {
    if (!class_exists('ZipArchive')) {
        return ['ok' => false, 'err' => 'PHP zip extension is not available.'];
    }
    $zip = new ZipArchive();
    if ($zip->open($zipPath) !== true) {
        return ['ok' => false, 'err' => 'Could not open zip archive.'];
    }
    $maxFiles = 5000;
    $maxBytes = 100 * 1024 * 1024;
    if ($zip->numFiles > $maxFiles) {
        $zip->close();
        return ['ok' => false, 'err' => 'Zip archive has too many files (limit: 5,000).'];
    }
    $total = 0;
    $entries = [];
    for ($i = 0; $i < $zip->numFiles; $i++) {
        $stat = $zip->statIndex($i);
        if (!$stat) {
            continue;
        }
        $name = str_replace('\\', '/', $stat['name']);
        if ($name === '' || strpos($name, "\0") !== false) {
            continue;
        }
        if (str_starts_with($name, '__MACOSX/') || basename($name) === '.DS_Store') {
            continue;
        }
        if (str_starts_with($name, '/') || preg_match('/^[a-zA-Z]:/', $name)) {
            $zip->close();
            return ['ok' => false, 'err' => 'Rejected unsafe absolute path in zip: ' . $name];
        }
        $extAttr = (int)($stat['external_attributes'] ?? 0);
        if ((($extAttr >> 16) & 0170000) === 0120000) {
            $zip->close();
            return ['ok' => false, 'err' => 'Rejected symlink inside zip: ' . $name];
        }
        $parts = [];
        foreach (explode('/', $name) as $seg) {
            if ($seg === '' || $seg === '.') {
                continue;
            }
            if ($seg === '..') {
                $zip->close();
                return ['ok' => false, 'err' => 'Rejected unsafe path traversal in zip: ' . $name];
            }
            $parts[] = $seg;
        }
        if (!$parts) {
            continue;
        }
        if ($stripTop !== '' && $parts[0] === $stripTop) {
            array_shift($parts);
            if (!$parts) {
                continue;
            }
        }
        $rel = implode('/', $parts);
        if (pidroid_is_secret_name($rel)) {
            continue;
        }
        $isDir = str_ends_with($name, '/');
        if (!$isDir) {
            $total += (int)($stat['size'] ?? 0);
            if ($total > $maxBytes) {
                $zip->close();
                return ['ok' => false, 'err' => 'Zip archive exceeds 100 MB uncompressed limit.'];
            }
        }
        $entries[] = ['index' => $i, 'rel' => $rel, 'dir' => $isDir];
    }
    if (!is_dir($destDir) && !@mkdir($destDir, 0755, true)) {
        $zip->close();
        return ['ok' => false, 'err' => 'Could not create target directory.'];
    }
    $realDest = realpath($destDir);
    if ($realDest === false) {
        $zip->close();
        return ['ok' => false, 'err' => 'Target directory is not accessible.'];
    }
    $count = 0;
    foreach ($entries as $e) {
        $target = $realDest . '/' . $e['rel'];
        if ($e['dir']) {
            if (!is_dir($target)) {
                @mkdir($target, 0755, true);
            }
            continue;
        }
        $parent = dirname($target);
        if (!is_dir($parent) && !@mkdir($parent, 0755, true)) {
            $zip->close();
            return ['ok' => false, 'err' => 'Failed creating directory for ' . $e['rel']];
        }
        $realParent = realpath($parent);
        if ($realParent === false || !str_starts_with($realParent . '/', $realDest . '/')) {
            $zip->close();
            return ['ok' => false, 'err' => 'Rejected path outside destination: ' . $e['rel']];
        }
        $in = $zip->getStream($zip->getNameIndex($e['index']));
        if (!$in) {
            continue;
        }
        $out = @fopen($realParent . '/' . basename($target), 'wb');
        if (!$out) {
            fclose($in);
            $zip->close();
            return ['ok' => false, 'err' => 'Failed writing file: ' . $e['rel']];
        }
        stream_copy_to_stream($in, $out);
        fclose($in);
        fclose($out);
        $count++;
    }
    $zip->close();
    return ['ok' => true, 'count' => $count];
}

function pidroid_inspect_zip($zipPath) {
    $zip = new ZipArchive();
    if ($zip->open($zipPath) !== true) {
        return null;
    }
    $topDirs = [];
    $rootFiles = [];
    $hasBundle = false;
    $infoBase = '';
    $hasThemeTpl = false;
    for ($i = 0; $i < $zip->numFiles; $i++) {
        $name = str_replace('\\', '/', (string)$zip->getNameIndex($i));
        if ($name === '' || str_starts_with($name, '__MACOSX/') || basename($name) === '.DS_Store') {
            continue;
        }
        $parts = array_values(array_filter(explode('/', $name), fn($p) => $p !== '' && $p !== '.'));
        if (!$parts) {
            continue;
        }
        if (count($parts) >= 2) {
            $topDirs[$parts[0]] = true;
            if (in_array($parts[0], ['modules', 'themes', 'plugins'], true)) {
                $hasBundle = true;
            }
            if (count($parts) === 2 && str_ends_with(strtolower($parts[1]), '.info')) {
                $infoBase = pathinfo($parts[1], PATHINFO_FILENAME);
            }
            if (count($parts) === 2 && strtolower($parts[1]) === 'page.tpl.php') {
                $hasThemeTpl = true;
            }
        } else {
            $rootFiles[] = $parts[0];
            if (str_ends_with(strtolower($parts[0]), '.info')) {
                $infoBase = pathinfo($parts[0], PATHINFO_FILENAME);
            }
            if (strtolower($parts[0]) === 'page.tpl.php') {
                $hasThemeTpl = true;
            }
        }
    }
    $zip->close();
    $singleTop = (count($topDirs) === 1 && count($rootFiles) === 0) ? array_key_first($topDirs) : '';
    return [
        'top_dirs' => array_keys($topDirs),
        'root_files' => $rootFiles,
        'single_top' => $singleTop,
        'has_bundle' => $hasBundle,
        'info_base' => $infoBase,
        'has_theme_tpl' => $hasThemeTpl,
    ];
}

function pidroid_normalize_info_crlf($modDir, $modName) {
    $infoPath = $modDir . '/' . $modName . '.info';
    if (!is_file($infoPath)) {
        return;
    }
    $raw = (string)file_get_contents($infoPath);
    $crlf = str_replace("\n", "\r\n", str_replace("\r\n", "\n", str_replace("\r", "\n", $raw)));
    if ($crlf !== $raw) {
        file_put_contents($infoPath, $crlf);
    }
}

function pidroid_lint_php($code) {
    if (!function_exists('proc_open')) {
        return ['ok' => true, 'msg' => ''];
    }
    $tmp = tempnam(sys_get_temp_dir(), 'jcowlint_');
    if ($tmp === false) {
        return ['ok' => true, 'msg' => ''];
    }
    file_put_contents($tmp, $code);
    $php = defined('PHP_BINARY') && PHP_BINARY ? PHP_BINARY : 'php84';
    $desc = [
        0 => ['pipe', 'r'],
        1 => ['pipe', 'w'],
        2 => ['pipe', 'w'],
    ];
    $proc = @proc_open([$php, '-l', $tmp], $desc, $pipes);
    if (!is_resource($proc)) {
        @unlink($tmp);
        return ['ok' => true, 'msg' => ''];
    }
    fclose($pipes[0]);
    $out = (string)stream_get_contents($pipes[1]);
    $err = (string)stream_get_contents($pipes[2]);
    fclose($pipes[1]);
    fclose($pipes[2]);
    $rc = proc_close($proc);
    @unlink($tmp);
    if ($rc === 0) {
        return ['ok' => true, 'msg' => ''];
    }
    $msg = trim(str_replace($tmp, 'file', $err . ' ' . $out));
    return ['ok' => false, 'msg' => $msg ?: 'PHP syntax error'];
}

function pidroid_activate_module($modName) {
    $modDir = pidroid_base_root() . '/modules/' . $modName;
    if (!is_dir($modDir)) {
        return;
    }
    $hooking = is_file($modDir . '/' . $modName . '.hook.php') ? 1 : 0;
    $res = sql_query("select id from jcow_modules where " . sa() . " name=?", [$modName]);
    if (sql_counts($res)) {
        sql_query("update jcow_modules set actived=1, hooking=? where " . sa() . " name=?", [$hooking, $modName]);
    } else {
        sql_insert(['name' => $modName, 'actived' => 1, 'hooking' => $hooking], 'jcow_modules');
    }
    $installFile = $modDir . '/' . $modName . '.install.php';
    if (is_file($installFile)) {
        include_once $installFile;
    }
}

function pidroid_handle_package_upload($defaultType = 'auto', $returnRoute = 'admin/plugins') {
    if (!pidroid_check_csrf()) {
        pidroid_flash_set('err', 'Security token expired. Please try again.');
        redirect($returnRoute);
        return;
    }
    if (empty($_FILES['pkg']) || !is_uploaded_file($_FILES['pkg']['tmp_name'])) {
        pidroid_flash_set('err', 'Please choose a .zip (or .php plugin) file to upload.');
        redirect($returnRoute);
        return;
    }
    $origName = (string)($_FILES['pkg']['name'] ?? '');
    $tmpPath = $_FILES['pkg']['tmp_name'];
    $ext = strtolower(pathinfo($origName, PATHINFO_EXTENSION));
    $type = (string)($_POST['pkg_type'] ?? $defaultType);
    if (!in_array($type, ['auto', 'module', 'plugin', 'theme'], true)) {
        $type = $defaultType;
    }
    $overwrite = !empty($_POST['overwrite']);
    $activate = !empty($_POST['activate']);
    $base = pidroid_base_root();

    if ($ext === 'php') {
        $targetDir = $base . '/plugins';
        if (!is_dir($targetDir)) {
            @mkdir($targetDir, 0755, true);
        }
        $fileSlug = pidroid_safe_slug(pathinfo($origName, PATHINFO_FILENAME));
        if ($fileSlug === '') {
            pidroid_flash_set('err', 'Invalid plugin filename.');
            redirect($returnRoute);
            return;
        }
        $dest = $targetDir . '/' . $fileSlug . '.php';
        if (is_file($dest) && !$overwrite) {
            pidroid_flash_set('err', 'Plugin "' . $fileSlug . '.php" already exists. Check "Overwrite" to replace it.');
            redirect($returnRoute);
            return;
        }
        if (is_file($dest)) {
            pidroid_backup_file($dest, 'plugins/' . $fileSlug . '.php');
        }
        if (!@move_uploaded_file($tmpPath, $dest)) {
            pidroid_flash_set('err', 'Failed saving plugin file.');
            redirect($returnRoute);
            return;
        }
        pidroid_flash_set('ok', 'Plugin "' . $fileSlug . '.php" uploaded to plugins/.');
        redirect($returnRoute);
        return;
    }

    if ($ext !== 'zip') {
        pidroid_flash_set('err', 'Unsupported file type ".' . $ext . '". Upload a .zip package or a .php plugin.');
        redirect($returnRoute);
        return;
    }

    $info = pidroid_inspect_zip($tmpPath);
    if (!$info) {
        pidroid_flash_set('err', 'Could not read the uploaded .zip file.');
        redirect($returnRoute);
        return;
    }

    if ($type === 'auto') {
        if ($info['has_bundle']) {
            $type = 'bundle';
        } elseif ($info['info_base'] !== '') {
            $type = 'module';
        } elseif ($info['has_theme_tpl']) {
            $type = 'theme';
        } else {
            $type = 'plugin';
        }
    }

    if ($type === 'bundle') {
        $stage = sys_get_temp_dir() . '/jcow_bundle_' . bin2hex(random_bytes(6));
        $res = pidroid_safe_extract_zip($tmpPath, $stage);
        if (!$res['ok']) {
            pidroid_rrmdir($stage);
            pidroid_flash_set('err', $res['err']);
            redirect($returnRoute);
            return;
        }
        $installed = [];
        foreach (['modules', 'themes', 'plugins'] as $bucket) {
            $srcBucket = $stage . '/' . $bucket;
            if (!is_dir($srcBucket)) {
                continue;
            }
            $dstBucket = $base . '/' . $bucket;
            if (!is_dir($dstBucket)) {
                @mkdir($dstBucket, 0755, true);
            }
            $items = @scandir($srcBucket) ?: [];
            foreach ($items as $it) {
                if ($it === '.' || $it === '..') {
                    continue;
                }
                $src = $srcBucket . '/' . $it;
                $dst = $dstBucket . '/' . $it;
                if (file_exists($dst) && !$overwrite) {
                    continue;
                }
                if (file_exists($dst)) {
                    if (is_dir($dst)) {
                        pidroid_backup_dir($dst, $bucket . '_' . $it);
                    } else {
                        pidroid_backup_file($dst, $bucket . '/' . $it);
                    }
                    pidroid_rrmdir($dst);
                }
                if (!pidroid_move_tree($src, $dst)) {
                    continue;
                }
                if ($bucket === 'modules' && is_dir($dst)) {
                    pidroid_normalize_info_crlf($dst, $it);
                    if ($activate) {
                        pidroid_activate_module($it);
                    }
                }
                $installed[] = $bucket . '/' . $it;
            }
        }
        pidroid_rrmdir($stage);
        if (!$installed) {
            pidroid_flash_set('warn', 'No packages installed (check Overwrite or zip layout).');
        } else {
            pidroid_flash_set('ok', 'Installed: ' . implode(', ', $installed));
        }
        redirect($returnRoute);
        return;
    }

    $bucket = ($type === 'module') ? 'modules' : (($type === 'theme') ? 'themes' : 'plugins');
    $targetName = '';
    $stripTop = '';
    if ($info['single_top'] !== '') {
        $targetName = pidroid_safe_slug($info['single_top']);
        $stripTop = $info['single_top'];
    } elseif ($type === 'module' && $info['info_base'] !== '') {
        $targetName = pidroid_safe_slug($info['info_base']);
    } else {
        $targetName = pidroid_safe_slug(pathinfo($origName, PATHINFO_FILENAME));
    }
    if ($targetName === '') {
        pidroid_flash_set('err', 'Could not determine a safe folder name for this archive.');
        redirect($returnRoute);
        return;
    }
    $destDir = $base . '/' . $bucket . '/' . $targetName;
    if (is_dir($destDir) && !$overwrite) {
        pidroid_flash_set('err', ucfirst($type) . ' "' . $targetName . '" already exists. Check "Overwrite" to replace it.');
        redirect($returnRoute);
        return;
    }
    $stage = sys_get_temp_dir() . '/jcow_pkg_' . bin2hex(random_bytes(6));
    $res = pidroid_safe_extract_zip($tmpPath, $stage, $stripTop);
    if (!$res['ok']) {
        pidroid_rrmdir($stage);
        pidroid_flash_set('err', $res['err']);
        redirect($returnRoute);
        return;
    }
    if (!is_dir($base . '/' . $bucket)) {
        @mkdir($base . '/' . $bucket, 0755, true);
    }
    if (is_dir($destDir)) {
        pidroid_backup_dir($destDir, $bucket . '_' . $targetName);
        pidroid_rrmdir($destDir);
    }
    if (!pidroid_move_tree($stage, $destDir)) {
        pidroid_safe_extract_zip($tmpPath, $destDir, $stripTop);
        pidroid_rrmdir($stage);
    }
    if ($type === 'module') {
        pidroid_normalize_info_crlf($destDir, $targetName);
        if ($activate) {
            pidroid_activate_module($targetName);
        }
    }
    $msg = ucfirst($type) . ' "' . $targetName . '" installed (' . (int)$res['count'] . ' files).';
    if ($type === 'module' && $activate) {
        $msg .= ' Module activated.';
    }
    pidroid_flash_set('ok', $msg);
    redirect($returnRoute);
}

function pidroid_admin_quickbar($active = 'modules') {
    do_auth(3);
    $csrf = pidroid_h(pidroid_csrf_token());
    $flash = pidroid_flash_html();
    $type = ($active === 'themes') ? 'theme' : 'module';
    $label = ($active === 'themes') ? 'theme' : 'module';
    $actionUrl = ($active === 'themes') ? url('admin/plugins/upload_theme') : url('admin/plugins/upload_module');
    $out = $flash
        . '<div style="background:#f8fafc;border:1px solid #dbe2ea;border-radius:6px;padding:12px 14px;margin-bottom:14px;">'
        . '<div style="display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:10px;">'
        . '<form method="post" enctype="multipart/form-data" action="' . $actionUrl . '" style="display:flex;flex-wrap:wrap;align-items:center;gap:8px;margin:0;">'
        . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
        . '<input type="hidden" name="pkg_type" value="' . $type . '" />'
        . '<strong><i class="fa fa-cloud-upload"></i> Upload ' . $label . ' (.zip):</strong> '
        . '<input type="file" name="pkg" accept=".zip" required style="max-width:220px;" />'
        . '<label style="font-weight:normal;margin:0;"><input type="checkbox" name="overwrite" value="1" checked /> Overwrite</label>';
    if ($type === 'module') {
        $out .= '<label style="font-weight:normal;margin:0;"><input type="checkbox" name="activate" value="1" checked /> Activate</label>';
    }
    $out .= '<button type="submit" class="btn btn-sm btn-primary"><i class="fa fa-upload"></i> Install</button>'
        . '</form>'
        . '<div style="display:flex;gap:8px;flex-wrap:wrap;">'
        . '<a href="' . url('admin/plugins') . '" class="btn btn-sm btn-default"><i class="fa fa-puzzle-piece"></i> Plugins &amp; Uploads</a>'
        . '<a href="' . url('admin/files') . '" class="btn btn-sm btn-default"><i class="fa fa-code"></i> File Editor</a>'
        . '</div></div></div>';
    c($out);
}

function pidroid_read_module_info($modName) {
    $path = pidroid_base_root() . '/modules/' . $modName . '/' . $modName . '.info';
    if (!is_file($path)) {
        return ['name' => $modName, 'version' => '—', 'type' => 'custom'];
    }
    $raw = str_replace("\r\n", "\n", (string)file_get_contents($path));
    $info = ['name' => $modName, 'version' => '—', 'type' => 'custom'];
    foreach (explode("\n", $raw) as $line) {
        if (!str_contains($line, '=')) {
            continue;
        }
        [$k, $v] = explode('=', $line, 2);
        $k = trim($k);
        $v = trim($v);
        if ($k === 'name' && $v !== '') $info['name'] = $v;
        if ($k === 'version' && $v !== '') $info['version'] = $v;
        if ($k === 'type' && $v !== '') $info['type'] = $v;
    }
    return $info;
}

function pidroid_admin_plugins($action = '', $item = '') {
    do_auth(3);
    nav(t('Plugins & Uploads'));
    set_title('Plugins, Modules & Themes');

    if ($action === 'upload' && $_SERVER['REQUEST_METHOD'] === 'POST') {
        pidroid_handle_package_upload('auto', 'admin/plugins');
        return;
    }
    if ($action === 'upload_module' && $_SERVER['REQUEST_METHOD'] === 'POST') {
        pidroid_handle_package_upload('module', 'admin/modules');
        return;
    }
    if ($action === 'upload_theme' && $_SERVER['REQUEST_METHOD'] === 'POST') {
        pidroid_handle_package_upload('theme', 'admin/themes');
        return;
    }
    if ($action === 'download') {
        $bucket = (string)($_GET['type'] ?? '');
        $name = (string)($_GET['name'] ?? '');
        if (!in_array($bucket, ['modules', 'themes', 'plugins'], true)
            || $name === '' || strpbrk($name, "/\\\0") !== false || $name === '.' || $name === '..') {
            pidroid_flash_set('err', 'Invalid download request.');
            redirect('admin/plugins');
            return;
        }
        $target = pidroid_base_root() . '/' . $bucket . '/' . $name;
        if (is_dir($target)) {
            pidroid_stream_zip_dir($target, $bucket . '-' . $name . '.zip');
            return;
        } elseif (is_file($target)) {
            while (ob_get_level() > 0) ob_end_clean();
            header('Content-Type: application/octet-stream');
            header('Content-Disposition: attachment; filename="' . basename($target) . '"');
            header('Content-Length: ' . (string)filesize($target));
            header('X-Content-Type-Options: nosniff');
            readfile($target);
            exit;
        }
        pidroid_flash_set('err', 'Package not found.');
        redirect('admin/plugins');
        return;
    }
    if ($action === 'delete' && $_SERVER['REQUEST_METHOD'] === 'POST') {
        if (!pidroid_check_csrf()) {
            pidroid_flash_set('err', 'Security token expired.');
            redirect('admin/plugins');
            return;
        }
        $bucket = (string)($_POST['type'] ?? '');
        $name = (string)($_POST['name'] ?? '');
        if (!in_array($bucket, ['modules', 'themes', 'plugins'], true)
            || $name === '' || strpbrk($name, "/\\\0") !== false || $name === '.' || $name === '..') {
            pidroid_flash_set('err', 'Invalid delete request.');
            redirect('admin/plugins');
            return;
        }
        if ($bucket === 'modules' && $name === 'admin') {
            pidroid_flash_set('err', 'Cannot delete the admin module.');
            redirect('admin/plugins');
            return;
        }
        if ($bucket === 'themes' && $name === get_gvar('theme_tpl')) {
            pidroid_flash_set('err', 'Switch to another theme before deleting the active theme.');
            redirect('admin/plugins');
            return;
        }
        $target = pidroid_base_root() . '/' . $bucket . '/' . $name;
        if (file_exists($target)) {
            if (is_dir($target)) {
                pidroid_backup_dir($target, 'deleted_' . $bucket . '_' . $name);
            } else {
                pidroid_backup_file($target, 'deleted_' . $bucket . '/' . $name);
            }
            pidroid_rrmdir($target);
            if ($bucket === 'modules') {
                sql_query("delete from jcow_modules where " . sa() . " name=?", [$name]);
            }
            pidroid_flash_set('ok', 'Removed ' . $bucket . '/' . $name . ' (backup saved in backups/).');
        }
        redirect('admin/plugins');
        return;
    }

    $csrf = pidroid_h(pidroid_csrf_token());
    $base = pidroid_base_root();
    c(pidroid_flash_html());
    c('<div style="background:#f8fafc;border:1px solid #dbe2ea;border-radius:6px;padding:16px;margin-bottom:16px;">'
        . '<h4 style="margin-top:0;"><i class="fa fa-cloud-upload"></i> Upload &amp; Install Module, Plugin, or Theme</h4>'
        . '<p class="sub" style="margin-bottom:10px;">Upload a <code>.zip</code> package (single module/theme/plugin, or a bundle containing <code>modules/</code>, <code>themes/</code>, <code>plugins/</code>) or a standalone <code>.php</code> plugin. Uploads are saved persistently in <code>@data/jcow</code> and survive restarts and Jcow updates.</p>'
        . '<form method="post" enctype="multipart/form-data" action="' . url('admin/plugins/upload') . '" style="display:flex;flex-wrap:wrap;gap:10px;align-items:center;">'
        . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
        . '<select name="pkg_type" class="form-control" style="width:auto;display:inline-block;">'
        . '<option value="auto">Auto-detect type</option>'
        . '<option value="module">Module (modules/)</option>'
        . '<option value="plugin">Plugin (plugins/)</option>'
        . '<option value="theme">Theme (themes/)</option>'
        . '</select>'
        . '<input type="file" name="pkg" accept=".zip,.php" required />'
        . '<label style="font-weight:normal;margin:0;"><input type="checkbox" name="overwrite" value="1" checked /> Overwrite existing</label>'
        . '<label style="font-weight:normal;margin:0;"><input type="checkbox" name="activate" value="1" checked /> Auto-activate module</label>'
        . '<button type="submit" class="btn btn-primary btn-sm"><i class="fa fa-upload"></i> Upload &amp; Install</button>'
        . '<a href="' . url('admin/files') . '" class="btn btn-default btn-sm"><i class="fa fa-code"></i> Open Full File Editor</a>'
        . '</form></div>');

    $activeMods = [];
    $res = sql_query("select name, actived from jcow_modules " . sa('', 'w'));
    while ($row = sql_fetch_array($res)) {
        $activeMods[$row['name']] = !empty($row['actived']);
    }

    // Modules table
    $html = '<h4>Modules (<code>modules/</code>)</h4><table class="table table-bordered table-striped" width="100%">'
        . '<tr><th>Folder</th><th>Name</th><th>Version</th><th>Status</th><th>Actions</th></tr>';
    $mods = is_dir($base . '/modules') ? (@scandir($base . '/modules') ?: []) : [];
    foreach ($mods as $m) {
        if ($m === '.' || $m === '..' || !is_dir($base . '/modules/' . $m)) continue;
        $mi = pidroid_read_module_info($m);
        $status = !empty($activeMods[$m]) ? '<span class="label label-success">Active</span>' : '<span class="label label-default">Inactive</span>';
        $editUrl = url('admin/files') . '&dir=' . rawurlencode('modules/' . $m);
        $dlUrl = url('admin/plugins/download') . '&type=modules&name=' . rawurlencode($m);
        $delBtn = ($m === 'admin') ? '' : '<form method="post" action="' . url('admin/plugins/delete') . '" style="display:inline;" onsubmit="return confirm(\'Remove module ' . pidroid_h($m) . '?\');">'
            . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
            . '<input type="hidden" name="type" value="modules" /><input type="hidden" name="name" value="' . pidroid_h($m) . '" />'
            . '<button type="submit" class="btn btn-xs btn-danger">Delete</button></form>';
        $html .= '<tr><td><code>' . pidroid_h($m) . '</code></td><td>' . pidroid_h($mi['name']) . '</td><td>' . pidroid_h($mi['version']) . '</td><td>' . $status . '</td>'
            . '<td style="white-space:nowrap;"><a class="btn btn-xs btn-default" href="' . $editUrl . '"><i class="fa fa-edit"></i> Edit</a> '
            . '<a class="btn btn-xs btn-default" href="' . $dlUrl . '"><i class="fa fa-download"></i> .zip</a> ' . $delBtn . '</td></tr>';
    }
    $html .= '</table>';

    // Plugins table
    $html .= '<h4>Plugins (<code>plugins/</code>)</h4><table class="table table-bordered table-striped" width="100%">'
        . '<tr><th>Name</th><th>Type</th><th>Actions</th></tr>';
    $plugins = is_dir($base . '/plugins') ? (@scandir($base . '/plugins') ?: []) : [];
    $foundPlugin = false;
    foreach ($plugins as $p) {
        if ($p === '.' || $p === '..') continue;
        $foundPlugin = true;
        $full = $base . '/plugins/' . $p;
        $isDir = is_dir($full);
        $editUrl = $isDir
            ? url('admin/files') . '&dir=' . rawurlencode('plugins/' . $p)
            : url('admin/files') . '&edit=' . rawurlencode('plugins/' . $p);
        $dlUrl = url('admin/plugins/download') . '&type=plugins&name=' . rawurlencode($p);
        $delBtn = '<form method="post" action="' . url('admin/plugins/delete') . '" style="display:inline;" onsubmit="return confirm(\'Remove plugin ' . pidroid_h($p) . '?\');">'
            . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
            . '<input type="hidden" name="type" value="plugins" /><input type="hidden" name="name" value="' . pidroid_h($p) . '" />'
            . '<button type="submit" class="btn btn-xs btn-danger">Delete</button></form>';
        $html .= '<tr><td><code>' . pidroid_h($p) . '</code></td><td>' . ($isDir ? 'Folder' : 'File') . '</td>'
            . '<td style="white-space:nowrap;"><a class="btn btn-xs btn-default" href="' . $editUrl . '"><i class="fa fa-edit"></i> Edit</a> '
            . '<a class="btn btn-xs btn-default" href="' . $dlUrl . '"><i class="fa fa-download"></i> Download</a> ' . $delBtn . '</td></tr>';
    }
    if (!$foundPlugin) {
        $html .= '<tr><td colspan="3" class="sub">No plugins uploaded yet.</td></tr>';
    }
    $html .= '</table>';

    // Themes table
    $activeTheme = (string)get_gvar('theme_tpl');
    $html .= '<h4>Themes (<code>themes/</code>)</h4><table class="table table-bordered table-striped" width="100%">'
        . '<tr><th>Theme</th><th>Status</th><th>Actions</th></tr>';
    $themes = is_dir($base . '/themes') ? (@scandir($base . '/themes') ?: []) : [];
    foreach ($themes as $th) {
        if ($th === '.' || $th === '..' || !is_dir($base . '/themes/' . $th)) continue;
        $status = ($th === $activeTheme) ? '<span class="label label-success">Active</span>' : '<span class="label label-default">Available</span>';
        $editUrl = url('admin/files') . '&dir=' . rawurlencode('themes/' . $th);
        $dlUrl = url('admin/plugins/download') . '&type=themes&name=' . rawurlencode($th);
        $delBtn = ($th === $activeTheme) ? '' : '<form method="post" action="' . url('admin/plugins/delete') . '" style="display:inline;" onsubmit="return confirm(\'Remove theme ' . pidroid_h($th) . '?\');">'
            . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
            . '<input type="hidden" name="type" value="themes" /><input type="hidden" name="name" value="' . pidroid_h($th) . '" />'
            . '<button type="submit" class="btn btn-xs btn-danger">Delete</button></form>';
        $html .= '<tr><td><code>' . pidroid_h($th) . '</code></td><td>' . $status . '</td>'
            . '<td style="white-space:nowrap;"><a class="btn btn-xs btn-default" href="' . $editUrl . '"><i class="fa fa-edit"></i> Edit</a> '
            . '<a class="btn btn-xs btn-default" href="' . $dlUrl . '"><i class="fa fa-download"></i> .zip</a> ' . $delBtn . '</td></tr>';
    }
    $html .= '</table>';
    c($html);
    section_close('Plugins, Modules & Themes');
}

function pidroid_is_editable_file($path) {
    $ext = strtolower(pathinfo($path, PATHINFO_EXTENSION));
    $allowed = ['php', 'inc', 'info', 'css', 'js', 'json', 'html', 'htm', 'tpl', 'sql', 'txt', 'md', 'xml', 'ini', 'yml', 'yaml', 'htaccess', 'svg', 'csv', 'sh'];
    if (in_array($ext, $allowed, true)) {
        return true;
    }
    $bn = strtolower(basename($path));
    return in_array($bn, ['.htaccess', 'license', 'readme'], true);
}

function pidroid_admin_files($action = '') {
    do_auth(3);
    nav(t('File Editor'));
    set_title('Jcow File Editor');

    $dirRel = pidroid_norm_rel($_REQUEST['dir'] ?? '');
    if ($dirRel === null) {
        $dirRel = '';
    }
    $filesUrl = fn($d = '') => url('admin/files') . ($d !== '' ? '&dir=' . rawurlencode($d) : '');

    if ($action === 'download') {
        $target = pidroid_resolve_existing($_GET['path'] ?? '');
        if (!$target) {
            pidroid_flash_set('err', 'File not found.');
            redirect('admin/files');
            return;
        }
        if (is_dir($target['real'])) {
            $zname = ($target['rel'] === '' ? 'jcow-site' : str_replace('/', '-', $target['rel'])) . '.zip';
            pidroid_stream_zip_dir($target['real'], $zname);
            return;
        }
        while (ob_get_level() > 0) ob_end_clean();
        header('Content-Type: application/octet-stream');
        header('Content-Disposition: attachment; filename="' . basename($target['full']) . '"');
        header('Content-Length: ' . (string)filesize($target['real']));
        header('X-Content-Type-Options: nosniff');
        readfile($target['real']);
        exit;
    }

    if ($_SERVER['REQUEST_METHOD'] === 'POST') {
        if (!pidroid_check_csrf()) {
            pidroid_flash_set('err', 'Security token expired. Please try again.');
            pidroid_redirect_to($filesUrl($dirRel));
        }
        if ($action === 'save') {
            $target = pidroid_resolve_existing($_POST['path'] ?? '');
            if (!$target || !is_file($target['real'])) {
                pidroid_flash_set('err', 'File not found or not allowed.');
                pidroid_redirect_to($filesUrl($dirRel));
            }
            $content = (string)($_POST['content'] ?? '');
            $ext = strtolower(pathinfo($target['real'], PATHINFO_EXTENSION));
            $skipLint = !empty($_POST['skip_lint']);
            if (!$skipLint && ($ext === 'php' || $ext === 'inc')) {
                $lint = pidroid_lint_php($content);
                if (!$lint['ok']) {
                    $_SESSION['pidroid_unsaved'] = ['path' => $target['rel'], 'content' => $content];
                    pidroid_flash_set('err', 'PHP syntax error (not saved): ' . $lint['msg']);
                    pidroid_redirect_to(url('admin/files') . '&edit=' . rawurlencode($target['rel']));
                }
            }
            pidroid_backup_file($target['real'], $target['rel']);
            $tmp = $target['real'] . '.pidroid.tmp';
            if (@file_put_contents($tmp, $content) !== false && @rename($tmp, $target['real'])) {
                unset($_SESSION['pidroid_unsaved']);
                pidroid_flash_set('ok', 'Saved ' . $target['rel'] . ' (previous version backed up).');
            } else {
                @unlink($tmp);
                if (@file_put_contents($target['real'], $content) !== false) {
                    unset($_SESSION['pidroid_unsaved']);
                    pidroid_flash_set('ok', 'Saved ' . $target['rel'] . ' (previous version backed up).');
                } else {
                    pidroid_flash_set('err', 'Failed writing ' . $target['rel']);
                }
            }
            pidroid_redirect_to(url('admin/files') . '&edit=' . rawurlencode($target['rel']));
        }
        if ($action === 'mkdir') {
            $np = pidroid_resolve_new($dirRel, $_POST['name'] ?? '');
            if (!$np || file_exists($np['real'])) {
                pidroid_flash_set('err', 'Invalid folder name or folder already exists.');
            } elseif (@mkdir($np['real'], 0755, true)) {
                pidroid_flash_set('ok', 'Created folder ' . $np['rel']);
            } else {
                pidroid_flash_set('err', 'Could not create folder.');
            }
            pidroid_redirect_to($filesUrl($dirRel));
        }
        if ($action === 'mkfile') {
            $np = pidroid_resolve_new($dirRel, $_POST['name'] ?? '');
            if (!$np || file_exists($np['real'])) {
                pidroid_flash_set('err', 'Invalid file name or file already exists.');
                pidroid_redirect_to($filesUrl($dirRel));
            }
            if (@file_put_contents($np['real'], '') !== false) {
                pidroid_flash_set('ok', 'Created file ' . $np['rel']);
                pidroid_redirect_to(url('admin/files') . '&edit=' . rawurlencode($np['rel']));
            }
            pidroid_flash_set('err', 'Could not create file.');
            pidroid_redirect_to($filesUrl($dirRel));
        }
        if ($action === 'upload') {
            $dir = pidroid_resolve_existing($dirRel);
            if (!$dir || !is_dir($dir['real']) || empty($_FILES['file']) || !is_uploaded_file($_FILES['file']['tmp_name'])) {
                pidroid_flash_set('err', 'Please select a file to upload.');
                pidroid_redirect_to($filesUrl($dirRel));
            }
            $orig = basename(str_replace('\\', '/', (string)$_FILES['file']['name']));
            if ($orig === '' || $orig === '.' || $orig === '..' || pidroid_is_secret_name($orig)) {
                pidroid_flash_set('err', 'Invalid filename.');
                pidroid_redirect_to($filesUrl($dirRel));
            }
            $ext = strtolower(pathinfo($orig, PATHINFO_EXTENSION));
            if ($ext === 'zip' && !empty($_POST['extract_zip'])) {
                $r = pidroid_safe_extract_zip($_FILES['file']['tmp_name'], $dir['real']);
                pidroid_flash_set($r['ok'] ? 'ok' : 'err', $r['ok'] ? ('Extracted ' . (int)$r['count'] . ' files into /' . $dir['rel']) : $r['err']);
            } else {
                $dest = $dir['real'] . '/' . $orig;
                if (is_file($dest)) {
                    pidroid_backup_file($dest, ($dir['rel'] === '' ? $orig : $dir['rel'] . '/' . $orig));
                }
                if (@move_uploaded_file($_FILES['file']['tmp_name'], $dest)) {
                    pidroid_flash_set('ok', 'Uploaded ' . $orig);
                } else {
                    pidroid_flash_set('err', 'Upload failed.');
                }
            }
            pidroid_redirect_to($filesUrl($dirRel));
        }
        if ($action === 'rename') {
            $target = pidroid_resolve_existing($_POST['path'] ?? '');
            $newName = trim((string)($_POST['new_name'] ?? ''));
            if (!$target || $target['rel'] === '' || $target['rel'] === 'my/config.php'
                || $newName === '' || strpbrk($newName, "/\\\0") !== false || $newName === '.' || $newName === '..'
                || pidroid_is_secret_name($newName)) {
                pidroid_flash_set('err', 'Invalid rename request.');
            } else {
                $dst = dirname($target['full']) . '/' . $newName;
                if (file_exists($dst)) {
                    pidroid_flash_set('err', 'A file or folder with that name already exists.');
                } elseif (@rename($target['full'], $dst)) {
                    pidroid_flash_set('ok', 'Renamed to ' . $newName);
                } else {
                    pidroid_flash_set('err', 'Rename failed.');
                }
            }
            pidroid_redirect_to($filesUrl($dirRel));
        }
        if ($action === 'delete') {
            $target = pidroid_resolve_existing($_POST['path'] ?? '');
            if (!$target || $target['rel'] === '' || $target['rel'] === 'my/config.php') {
                pidroid_flash_set('err', 'That path cannot be deleted here.');
            } else {
                if (is_dir($target['real']) && !is_link($target['full'])) {
                    pidroid_backup_dir($target['real'], 'del_' . $target['rel']);
                } elseif (is_file($target['real'])) {
                    pidroid_backup_file($target['real'], 'del_' . $target['rel']);
                }
                if (is_link($target['full'])) {
                    pidroid_flash_set('err', 'Refusing to delete persistent mount symlink "' . $target['rel'] . '". Delete files inside it instead.');
                } else {
                    pidroid_rrmdir($target['full']);
                    pidroid_flash_set('ok', 'Deleted ' . $target['rel'] . ' (backup saved in backups/).');
                }
            }
            pidroid_redirect_to($filesUrl($dirRel));
        }
    }

    $csrf = pidroid_h(pidroid_csrf_token());
    c(pidroid_flash_html());
    c('<div style="background:#f8fafc;border:1px solid #dbe2ea;border-radius:6px;padding:10px 14px;margin-bottom:12px;font-size:13px;">'
        . '<i class="fa fa-info-circle"></i> <strong>Persistence:</strong> <code>modules/</code>, <code>themes/</code>, <code>plugins/</code>, <code>custom/</code>, <code>uploads/</code>, and <code>my/config.php</code> are stored in <code>@data/jcow</code> and survive updates. Edits to core files are automatically backed up in <code>@data/jcow/backups/</code>.'
        . ' <a href="' . url('admin/plugins') . '" class="btn btn-xs btn-default" style="margin-left:8px;"><i class="fa fa-cloud-upload"></i> Plugins &amp; Uploads</a></div>');

    // Edit view
    if (!empty($_GET['edit'])) {
        $target = pidroid_resolve_existing($_GET['edit']);
        if (!$target || !is_file($target['real'])) {
            c('<div class="alert alert-danger">File not found or restricted.</div>');
            section_close('File Editor');
            return;
        }
        $parentRel = dirname($target['rel']);
        if ($parentRel === '.') $parentRel = '';
        $size = (int)filesize($target['real']);
        if ($size > 2 * 1024 * 1024) {
            c('<div class="alert alert-warning">File is larger than 2 MB. Download it to edit locally.</div>'
                . '<a class="btn btn-default btn-sm" href="' . url('admin/files/download') . '&path=' . rawurlencode($target['rel']) . '">Download</a> '
                . '<a class="btn btn-default btn-sm" href="' . $filesUrl($parentRel) . '">Back</a>');
            section_close('File Editor');
            return;
        }
        $content = (string)file_get_contents($target['real']);
        if (!empty($_SESSION['pidroid_unsaved']) && $_SESSION['pidroid_unsaved']['path'] === $target['rel']) {
            $content = (string)$_SESSION['pidroid_unsaved']['content'];
            unset($_SESSION['pidroid_unsaved']);
        }
        c('<p><a href="' . $filesUrl($parentRel) . '" class="btn btn-xs btn-default"><i class="fa fa-arrow-left"></i> Back to /' . pidroid_h($parentRel) . '</a> '
            . 'Editing: <code>/' . pidroid_h($target['rel']) . '</code> (' . number_format($size) . ' bytes) '
            . '<a href="' . url('admin/files/download') . '&path=' . rawurlencode($target['rel']) . '" class="btn btn-xs btn-default"><i class="fa fa-download"></i> Download</a></p>'
            . '<form method="post" action="' . url('admin/files/save') . '&dir=' . rawurlencode($parentRel) . '">'
            . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
            . '<input type="hidden" name="path" value="' . pidroid_h($target['rel']) . '" />'
            . '<textarea name="content" id="pidroid-code" spellcheck="false" style="width:100%;height:520px;font-family:monospace;font-size:13px;line-height:1.45;padding:10px;border:1px solid #cbd5e1;border-radius:4px;white-space:pre;tab-size:4;">' . pidroid_h($content) . '</textarea>'
            . '<div style="margin-top:10px;display:flex;gap:12px;align-items:center;flex-wrap:wrap;">'
            . '<button type="submit" class="btn btn-primary btn-sm"><i class="fa fa-save"></i> Save Changes</button>'
            . '<label style="font-weight:normal;margin:0;"><input type="checkbox" name="skip_lint" value="1" /> Skip PHP syntax check</label>'
            . '<a href="' . $filesUrl($parentRel) . '" class="btn btn-default btn-sm">Cancel</a>'
            . '</div></form>'
            . '<script>(function(){var t=document.getElementById("pidroid-code");if(!t)return;t.addEventListener("keydown",function(e){if(e.key==="Tab"){e.preventDefault();var s=this.selectionStart,en=this.selectionEnd;this.value=this.value.substring(0,s)+"    "+this.value.substring(en);this.selectionStart=this.selectionEnd=s+4;}});})();</script>');
        section_close('Edit: /' . $target['rel']);
        return;
    }

    // Directory browser view
    $dir = pidroid_resolve_existing($dirRel);
    if (!$dir || !is_dir($dir['real'])) {
        $dir = pidroid_resolve_existing('');
        $dirRel = '';
    }
    $crumbs = '<a href="' . $filesUrl('') . '">/jcow</a>';
    if ($dirRel !== '') {
        $acc = '';
        foreach (explode('/', $dirRel) as $seg) {
            $acc = $acc === '' ? $seg : ($acc . '/' . $seg);
            $crumbs .= ' / <a href="' . $filesUrl($acc) . '">' . pidroid_h($seg) . '</a>';
        }
    }
    $toolbar = '<div style="margin-bottom:10px;display:flex;flex-wrap:wrap;gap:10px;align-items:center;justify-content:space-between;">'
        . '<div><strong>Path:</strong> ' . $crumbs . '</div>'
        . '<a class="btn btn-xs btn-default" href="' . url('admin/files/download') . '&path=' . rawurlencode($dirRel) . '"><i class="fa fa-download"></i> Download folder (.zip)</a>'
        . '</div>'
        . '<div style="display:flex;flex-wrap:wrap;gap:8px;margin-bottom:12px;">'
        . '<form method="post" action="' . url('admin/files/mkfile') . '&dir=' . rawurlencode($dirRel) . '" style="display:flex;gap:4px;">'
        . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
        . '<input type="text" name="name" placeholder="new-file.php" required style="width:140px;padding:3px 6px;" />'
        . '<button type="submit" class="btn btn-xs btn-default"><i class="fa fa-file-o"></i> New file</button></form>'
        . '<form method="post" action="' . url('admin/files/mkdir') . '&dir=' . rawurlencode($dirRel) . '" style="display:flex;gap:4px;">'
        . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
        . '<input type="text" name="name" placeholder="new-folder" required style="width:130px;padding:3px 6px;" />'
        . '<button type="submit" class="btn btn-xs btn-default"><i class="fa fa-folder-o"></i> New folder</button></form>'
        . '<form method="post" enctype="multipart/form-data" action="' . url('admin/files/upload') . '&dir=' . rawurlencode($dirRel) . '" style="display:flex;gap:6px;align-items:center;flex-wrap:wrap;">'
        . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
        . '<input type="file" name="file" required style="max-width:200px;" />'
        . '<label style="font-weight:normal;margin:0;"><input type="checkbox" name="extract_zip" value="1" checked /> Extract .zip</label>'
        . '<button type="submit" class="btn btn-xs btn-primary"><i class="fa fa-upload"></i> Upload</button></form>'
        . '</div>';

    $items = @scandir($dir['real']) ?: [];
    $dirs = [];
    $files = [];
    foreach ($items as $it) {
        if ($it === '.' || $it === '..' || pidroid_is_secret_name($it)) continue;
        $childFull = $dir['full'] . '/' . $it;
        if (is_dir($childFull)) {
            $dirs[] = $it;
        } elseif (is_file($childFull)) {
            $files[] = $it;
        }
    }
    sort($dirs, SORT_NATURAL | SORT_FLAG_CASE);
    sort($files, SORT_NATURAL | SORT_FLAG_CASE);

    $tbl = '<table class="table table-bordered table-striped" width="100%">'
        . '<tr><th>Name</th><th style="width:100px;">Size</th><th style="width:260px;">Actions</th></tr>';
    if ($dirRel !== '') {
        $up = dirname($dirRel);
        if ($up === '.') $up = '';
        $tbl .= '<tr><td colspan="3"><a href="' . $filesUrl($up) . '"><i class="fa fa-level-up"></i> .. (Parent folder)</a></td></tr>';
    }
    foreach ($dirs as $d) {
        $rel = $dirRel === '' ? $d : ($dirRel . '/' . $d);
        $isLink = is_link($dir['full'] . '/' . $d);
        $badge = $isLink ? ' <span class="label label-info">persistent</span>' : '';
        $tbl .= '<tr><td><i class="fa fa-folder"></i> <a href="' . $filesUrl($rel) . '">' . pidroid_h($d) . '</a>' . $badge . '</td>'
            . '<td>—</td><td style="white-space:nowrap;">'
            . '<a class="btn btn-xs btn-default" href="' . url('admin/files/download') . '&path=' . rawurlencode($rel) . '"><i class="fa fa-download"></i> .zip</a> ';
        if (!$isLink) {
            $tbl .= '<form method="post" action="' . url('admin/files/delete') . '&dir=' . rawurlencode($dirRel) . '" style="display:inline;" onsubmit="return confirm(\'Delete folder ' . pidroid_h($d) . '?\');">'
                . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
                . '<input type="hidden" name="path" value="' . pidroid_h($rel) . '" />'
                . '<button type="submit" class="btn btn-xs btn-danger">Delete</button></form>';
        }
        $tbl .= '</td></tr>';
    }
    foreach ($files as $f) {
        $rel = $dirRel === '' ? $f : ($dirRel . '/' . $f);
        $sz = @filesize($dir['full'] . '/' . $f) ?: 0;
        $editable = pidroid_is_editable_file($f);
        $nameHtml = $editable
            ? '<a href="' . url('admin/files') . '&edit=' . rawurlencode($rel) . '">' . pidroid_h($f) . '</a>'
            : pidroid_h($f);
        $tbl .= '<tr><td><i class="fa fa-file-text-o"></i> ' . $nameHtml . '</td>'
            . '<td>' . number_format($sz) . ' B</td><td style="white-space:nowrap;">';
        if ($editable) {
            $tbl .= '<a class="btn btn-xs btn-default" href="' . url('admin/files') . '&edit=' . rawurlencode($rel) . '"><i class="fa fa-edit"></i> Edit</a> ';
        }
        $tbl .= '<a class="btn btn-xs btn-default" href="' . url('admin/files/download') . '&path=' . rawurlencode($rel) . '"><i class="fa fa-download"></i></a> ';
        if ($rel !== 'my/config.php') {
            $tbl .= '<button type="button" class="btn btn-xs btn-default" onclick="pidroidRename(\'' . pidroid_h(addslashes($rel)) . '\',\'' . pidroid_h(addslashes($f)) . '\')">Rename</button> '
                . '<form method="post" action="' . url('admin/files/delete') . '&dir=' . rawurlencode($dirRel) . '" style="display:inline;" onsubmit="return confirm(\'Delete ' . pidroid_h($f) . '?\');">'
                . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
                . '<input type="hidden" name="path" value="' . pidroid_h($rel) . '" />'
                . '<button type="submit" class="btn btn-xs btn-danger">Delete</button></form>';
        }
        $tbl .= '</td></tr>';
    }
    $tbl .= '</table>'
        . '<form id="pidroid-rename-form" method="post" action="' . url('admin/files/rename') . '&dir=' . rawurlencode($dirRel) . '" style="display:none;">'
        . '<input type="hidden" name="pidroid_csrf" value="' . $csrf . '" />'
        . '<input type="hidden" name="path" id="pidroid-rename-path" value="" />'
        . '<input type="hidden" name="new_name" id="pidroid-rename-name" value="" />'
        . '</form>'
        . '<script>function pidroidRename(p,n){var v=window.prompt("Rename "+n+" to:",n);if(!v||v===n)return;document.getElementById("pidroid-rename-path").value=p;document.getElementById("pidroid-rename-name").value=v;document.getElementById("pidroid-rename-form").submit();}</script>';
    c($toolbar . $tbl);
    section_close('Jcow File Editor');
}
