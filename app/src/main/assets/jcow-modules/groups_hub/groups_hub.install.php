<?php
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_groups (
    id INT AUTO_INCREMENT PRIMARY KEY,
    owner_uid INT NOT NULL,
    name VARCHAR(100) NOT NULL,
    description TEXT NOT NULL,
    category VARCHAR(60) NOT NULL DEFAULT 'General',
    created INT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_group_members (
    group_id INT NOT NULL,
    uid INT NOT NULL,
    joined INT NOT NULL,
    PRIMARY KEY (group_id, uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_group_posts (
    id INT AUTO_INCREMENT PRIMARY KEY,
    group_id INT NOT NULL,
    uid INT NOT NULL,
    body TEXT NOT NULL,
    created INT NOT NULL,
    INDEX idx_grp (group_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_events (
    id INT AUTO_INCREMENT PRIMARY KEY,
    owner_uid INT NOT NULL,
    title VARCHAR(140) NOT NULL,
    description TEXT NOT NULL,
    location VARCHAR(160) NOT NULL DEFAULT '',
    event_time VARCHAR(40) NOT NULL DEFAULT '',
    created INT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_event_rsvps (
    event_id INT NOT NULL,
    uid INT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'going',
    PRIMARY KEY (event_id, uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
