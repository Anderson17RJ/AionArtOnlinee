package com.aionemu.gameserver.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.database.DatabaseFactory;

public final class BattlePassClaimDAO {

	private static final Logger log = LoggerFactory.getLogger(BattlePassClaimDAO.class);

	private BattlePassClaimDAO() {
	}

	public static boolean reserve(int seasonId, int playerId, String track, int level, int itemId, long quantity) {
		String sql = "INSERT IGNORE INTO battle_pass_claims "
			+ "(season_id, player_id, reward_track, reward_level, item_id, quantity, claimed_at) "
			+ "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)";
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(sql)) {
			stmt.setInt(1, seasonId);
			stmt.setInt(2, playerId);
			stmt.setString(3, track);
			stmt.setInt(4, level);
			stmt.setInt(5, itemId);
			stmt.setLong(6, quantity);
			return stmt.executeUpdate() == 1;
		} catch (SQLException e) {
			log.error("Could not reserve Battle Pass reward for player " + playerId, e);
			return false;
		}
	}

	public static void release(int seasonId, int playerId, String track, int level) {
		String sql = "DELETE FROM battle_pass_claims WHERE season_id=? AND player_id=? AND reward_track=? AND reward_level=?";
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(sql)) {
			stmt.setInt(1, seasonId);
			stmt.setInt(2, playerId);
			stmt.setString(3, track);
			stmt.setInt(4, level);
			stmt.executeUpdate();
		} catch (SQLException e) {
			log.error("Could not release Battle Pass reward reservation for player " + playerId, e);
		}
	}

	public static Set<String> loadClaimed(int seasonId, int playerId) {
		Set<String> claimed = new HashSet<>();
		String sql = "SELECT reward_track, reward_level FROM battle_pass_claims WHERE season_id=? AND player_id=?";
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(sql)) {
			stmt.setInt(1, seasonId);
			stmt.setInt(2, playerId);
			try (var rs = stmt.executeQuery()) {
				while (rs.next())
					claimed.add(rs.getString("reward_track") + ":" + rs.getInt("reward_level"));
			}
		} catch (SQLException e) {
			log.error("Could not load Battle Pass claims for player " + playerId, e);
		}
		return claimed;
	}
}
