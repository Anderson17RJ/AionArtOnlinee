package com.aionemu.gameserver.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.database.DatabaseFactory;

public final class BattlePassProgressDAO {

	private static final Logger log = LoggerFactory.getLogger(BattlePassProgressDAO.class);

	private BattlePassProgressDAO() {
	}

	public static Progress loadOrCreate(int seasonId, int playerId) {
		String insertSql = "INSERT IGNORE INTO battle_pass_progress "
			+ "(season_id, player_id, current_level, current_xp, premium_unlocked, updated_at) "
			+ "VALUES (?, ?, 1, 0, 0, CURRENT_TIMESTAMP)";
		String selectSql = "SELECT current_level, current_xp, premium_unlocked "
			+ "FROM battle_pass_progress WHERE season_id=? AND player_id=?";
		try (Connection con = DatabaseFactory.getConnection()) {
			try (PreparedStatement stmt = con.prepareStatement(insertSql)) {
				stmt.setInt(1, seasonId);
				stmt.setInt(2, playerId);
				stmt.executeUpdate();
			}
			try (PreparedStatement stmt = con.prepareStatement(selectSql)) {
				stmt.setInt(1, seasonId);
				stmt.setInt(2, playerId);
				try (ResultSet rs = stmt.executeQuery()) {
					if (rs.next())
						return new Progress(rs.getInt("current_level"), rs.getInt("current_xp"), rs.getBoolean("premium_unlocked"));
				}
			}
		} catch (SQLException e) {
			log.error("Could not load Battle Pass progress for player " + playerId, e);
		}
		return null;
	}

	public static boolean update(int seasonId, int playerId, int currentLevel, int currentXp, boolean premiumUnlocked) {
		String sql = "UPDATE battle_pass_progress SET current_level=?, current_xp=?, premium_unlocked=?, updated_at=CURRENT_TIMESTAMP "
			+ "WHERE season_id=? AND player_id=?";
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(sql)) {
			stmt.setInt(1, currentLevel);
			stmt.setInt(2, currentXp);
			stmt.setBoolean(3, premiumUnlocked);
			stmt.setInt(4, seasonId);
			stmt.setInt(5, playerId);
			return stmt.executeUpdate() == 1;
		} catch (SQLException e) {
			log.error("Could not update Battle Pass progress for player " + playerId, e);
			return false;
		}
	}

	public record Progress(int currentLevel, int currentXp, boolean premiumUnlocked) {
	}
}
