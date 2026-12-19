CREATE TABLE IF NOT EXISTS `battle_pass_claims` (
  `season_id` int unsigned NOT NULL,
  `player_id` int unsigned NOT NULL,
  `reward_track` varchar(16) NOT NULL,
  `reward_level` tinyint unsigned NOT NULL,
  `item_id` int unsigned NOT NULL,
  `quantity` bigint unsigned NOT NULL,
  `claimed_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`season_id`, `player_id`, `reward_track`, `reward_level`),
  KEY `idx_battle_pass_claims_player` (`player_id`, `season_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;
