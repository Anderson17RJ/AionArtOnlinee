CREATE TABLE IF NOT EXISTS `battle_pass_progress` (
  `season_id` int unsigned NOT NULL,
  `player_id` int unsigned NOT NULL,
  `current_level` tinyint unsigned NOT NULL DEFAULT 1,
  `current_xp` int unsigned NOT NULL DEFAULT 0,
  `premium_unlocked` tinyint(1) unsigned NOT NULL DEFAULT 0,
  `updated_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`season_id`, `player_id`),
  KEY `idx_battle_pass_progress_player` (`player_id`, `season_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;
