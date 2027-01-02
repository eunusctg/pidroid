<?php
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_reels (
    id INT AUTO_INCREMENT PRIMARY KEY,
    uid INT NOT NULL,
    caption VARCHAR(400) NOT NULL DEFAULT '',
    video_path VARCHAR(255) NOT NULL DEFAULT '',
    video_url VARCHAR(500) NOT NULL DEFAULT '',
    created INT NOT NULL,
    INDEX idx_uid (uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_reel_likes (
    reel_id INT NOT NULL,
    uid INT NOT NULL,
    PRIMARY KEY (reel_id, uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_reel_comments (
    id INT AUTO_INCREMENT PRIMARY KEY,
    reel_id INT NOT NULL,
    uid INT NOT NULL,
    body TEXT NOT NULL,
    created INT NOT NULL,
    INDEX idx_reel (reel_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
@mkdir('/opt/jcow/uploads/reels', 0755, true);
