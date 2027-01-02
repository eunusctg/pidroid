<?php
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_polls (
    id INT AUTO_INCREMENT PRIMARY KEY,
    uid INT NOT NULL,
    question VARCHAR(240) NOT NULL,
    created INT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_poll_options (
    id INT AUTO_INCREMENT PRIMARY KEY,
    poll_id INT NOT NULL,
    label VARCHAR(120) NOT NULL,
    INDEX idx_poll (poll_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_poll_votes (
    poll_id INT NOT NULL,
    uid INT NOT NULL,
    option_id INT NOT NULL,
    PRIMARY KEY (poll_id, uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
