CREATE TABLE IF NOT EXISTS `gacha_pity` (
  `player_id` int NOT NULL,
  `pulls_since_rare` int NOT NULL DEFAULT 0,
  PRIMARY KEY (`player_id`),
  CONSTRAINT `gacha_pity_player_fk` FOREIGN KEY (`player_id`) REFERENCES `players` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8;
