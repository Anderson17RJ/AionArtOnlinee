CREATE TABLE IF NOT EXISTS `battle_pass_mission_progress` (
  `season_id` int unsigned NOT NULL,
  `player_id` int unsigned NOT NULL,
  `mission_id` int unsigned NOT NULL,
  `cycle_reset_at` bigint unsigned NOT NULL,
  `progress` int unsigned NOT NULL DEFAULT 0,
  `target` int unsigned NOT NULL,
  `claimed` tinyint(1) unsigned NOT NULL DEFAULT 0,
  `updated_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`season_id`, `player_id`, `mission_id`),
  KEY `idx_battle_pass_missions_player` (`player_id`, `season_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;
