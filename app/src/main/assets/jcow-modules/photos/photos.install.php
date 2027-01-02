<?php
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_photos (
    id INT AUTO_INCREMENT PRIMARY KEY,
    uid INT NOT NULL,
    album VARCHAR(80) NOT NULL DEFAULT 'General',
    caption VARCHAR(500) NOT NULL DEFAULT '',
    image_path VARCHAR(255) NOT NULL,
    created INT NOT NULL,
    INDEX idx_uid (uid),
    INDEX idx_album (album)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_photo_likes (
    photo_id INT NOT NULL,
    uid INT NOT NULL,
    created INT NOT NULL,
    PRIMARY KEY (photo_id, uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_photo_comments (
    id INT AUTO_INCREMENT PRIMARY KEY,
    photo_id INT NOT NULL,
    uid INT NOT NULL,
    body TEXT NOT NULL,
    created INT NOT NULL,
    INDEX idx_photo (photo_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
@mkdir('/opt/jcow/uploads/photos', 0755, true);
