package com.aionemu.gameserver.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.database.DatabaseFactory;

public final class GachaPityDAO {

	private static final Logger log = LoggerFactory.getLogger(GachaPityDAO.class);

	private GachaPityDAO() {
	}

	public static Integer load(int playerId) {
		String sql = "SELECT pulls_since_rare FROM gacha_pity WHERE player_id=?";
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(sql)) {
			stmt.setInt(1, playerId);
			try (ResultSet rs = stmt.executeQuery()) {
				return rs.next() ? rs.getInt(1) : 0;
			}
		} catch (SQLException e) {
			log.error("Could not load gacha pity for player " + playerId, e);
			return null;
		}
	}

	public static boolean save(int playerId, int pullsSinceRare) {
		String sql = "INSERT INTO gacha_pity (player_id, pulls_since_rare) VALUES (?, ?) "
			+ "ON DUPLICATE KEY UPDATE pulls_since_rare=VALUES(pulls_since_rare)";
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(sql)) {
			stmt.setInt(1, playerId);
			stmt.setInt(2, pullsSinceRare);
			return stmt.executeUpdate() >= 0;
		} catch (SQLException e) {
			log.error("Could not save gacha pity for player " + playerId, e);
			return false;
		}
	}
}
