<?php
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_stories (
    id INT AUTO_INCREMENT PRIMARY KEY,
    uid INT NOT NULL,
    text_body VARCHAR(500) NOT NULL DEFAULT '',
    bg_style VARCHAR(120) NOT NULL DEFAULT 'linear-gradient(135deg,#1877f2,#42a5f5)',
    image_path VARCHAR(255) NOT NULL DEFAULT '',
    views INT NOT NULL DEFAULT 0,
    created INT NOT NULL,
    expires INT NOT NULL,
    INDEX idx_exp (expires),
    INDEX idx_uid (uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
@mkdir('/opt/jcow/uploads/stories', 0755, true);
