<?php
sql_query("CREATE TABLE IF NOT EXISTS jcow_ext_saved (
    uid INT NOT NULL,
    story_id INT NOT NULL,
    created INT NOT NULL,
    PRIMARY KEY (uid, story_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
