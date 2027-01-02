<?php
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_market (
    id INT AUTO_INCREMENT PRIMARY KEY,
    uid INT NOT NULL,
    title VARCHAR(140) NOT NULL,
    price VARCHAR(40) NOT NULL DEFAULT '',
    category VARCHAR(40) NOT NULL DEFAULT 'Other',
    item_cond VARCHAR(30) NOT NULL DEFAULT 'Used',
    location VARCHAR(100) NOT NULL DEFAULT '',
    description TEXT NOT NULL,
    contact VARCHAR(140) NOT NULL DEFAULT '',
    image_path VARCHAR(255) NOT NULL DEFAULT '',
    status VARCHAR(16) NOT NULL DEFAULT 'available',
    created INT NOT NULL,
    INDEX idx_cat (category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
@mkdir('/opt/jcow/uploads/market', 0755, true);
