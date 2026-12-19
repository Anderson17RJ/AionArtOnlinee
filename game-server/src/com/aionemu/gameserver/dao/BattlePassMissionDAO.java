package com.aionemu.gameserver.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.database.DatabaseFactory;

public final class BattlePassMissionDAO {

	private static final Logger log = LoggerFactory.getLogger(BattlePassMissionDAO.class);

	private BattlePassMissionDAO() {
	}

	public static MissionProgress loadOrCreate(int seasonId, int playerId, int missionId, long cycleResetAt, int target) {
		String upsert = "INSERT INTO battle_pass_mission_progress "
			+ "(season_id, player_id, mission_id, cycle_reset_at, progress, target, claimed) VALUES (?, ?, ?, ?, 0, ?, 0) "
			+ "ON DUPLICATE KEY UPDATE "
			+ "progress=IF(cycle_reset_at<>VALUES(cycle_reset_at),0,LEAST(progress,VALUES(target))), "
			+ "claimed=IF(cycle_reset_at<>VALUES(cycle_reset_at),0,claimed), "
			+ "cycle_reset_at=VALUES(cycle_reset_at), target=VALUES(target)";
		String select = "SELECT progress, claimed FROM battle_pass_mission_progress "
			+ "WHERE season_id=? AND player_id=? AND mission_id=?";
		try (Connection con = DatabaseFactory.getConnection()) {
			try (PreparedStatement stmt = con.prepareStatement(upsert)) {
				stmt.setInt(1, seasonId);
				stmt.setInt(2, playerId);
				stmt.setInt(3, missionId);
				stmt.setLong(4, cycleResetAt);
				stmt.setInt(5, target);
				stmt.executeUpdate();
			}
			try (PreparedStatement stmt = con.prepareStatement(select)) {
				stmt.setInt(1, seasonId);
				stmt.setInt(2, playerId);
				stmt.setInt(3, missionId);
				try (ResultSet rs = stmt.executeQuery()) {
					if (rs.next())
						return new MissionProgress(rs.getInt("progress"), rs.getBoolean("claimed"));
				}
			}
		} catch (SQLException e) {
			log.error("Could not load Battle Pass mission {} for player {}", missionId, playerId, e);
		}
		return null;
	}

	public static boolean increment(int seasonId, int playerId, int missionId, int amount) {
		String sql = "UPDATE battle_pass_mission_progress SET progress=LEAST(target, progress+?) "
			+ "WHERE season_id=? AND player_id=? AND mission_id=? AND claimed=0 AND progress<target";
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(sql)) {
			stmt.setInt(1, amount);
			stmt.setInt(2, seasonId);
			stmt.setInt(3, playerId);
			stmt.setInt(4, missionId);
			return stmt.executeUpdate() == 1;
		} catch (SQLException e) {
			log.error("Could not update Battle Pass mission {} for player {}", missionId, playerId, e);
			return false;
		}
	}

	public static boolean recordProgress(int seasonId, int playerId, int missionId, long cycleResetAt, int target, int amount) {
		String sql = "INSERT INTO battle_pass_mission_progress "
			+ "(season_id, player_id, mission_id, cycle_reset_at, progress, target, claimed) "
			+ "VALUES (?, ?, ?, ?, LEAST(?, ?), ?, 0) "
			+ "ON DUPLICATE KEY UPDATE "
			+ "progress=IF(cycle_reset_at<>VALUES(cycle_reset_at),LEAST(VALUES(progress),VALUES(target)),"
			+ "IF(claimed=1,LEAST(progress,VALUES(target)),LEAST(VALUES(target),progress+VALUES(progress)))), "
			+ "claimed=IF(cycle_reset_at<>VALUES(cycle_reset_at),0,claimed), "
			+ "cycle_reset_at=VALUES(cycle_reset_at), target=VALUES(target)";
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(sql)) {
			stmt.setInt(1, seasonId);
			stmt.setInt(2, playerId);
			stmt.setInt(3, missionId);
			stmt.setLong(4, cycleResetAt);
			stmt.setInt(5, amount);
			stmt.setInt(6, target);
			stmt.setInt(7, target);
			stmt.executeUpdate();
			return true;
		} catch (SQLException e) {
			log.error("Could not record Battle Pass mission {} for player {}", missionId, playerId, e);
			return false;
		}
	}

	public static boolean recordProgressBatch(int seasonId, int playerId, List<MissionUpdate> updates) {
		if (updates.isEmpty())
			return true;
		String sql = "INSERT INTO battle_pass_mission_progress "
			+ "(season_id, player_id, mission_id, cycle_reset_at, progress, target, claimed) "
			+ "VALUES (?, ?, ?, ?, LEAST(?, ?), ?, 0) "
			+ "ON DUPLICATE KEY UPDATE "
			+ "progress=IF(cycle_reset_at<>VALUES(cycle_reset_at),LEAST(VALUES(progress),VALUES(target)),"
			+ "IF(claimed=1,LEAST(progress,VALUES(target)),LEAST(VALUES(target),progress+VALUES(progress)))), "
			+ "claimed=IF(cycle_reset_at<>VALUES(cycle_reset_at),0,claimed), "
			+ "cycle_reset_at=VALUES(cycle_reset_at), target=VALUES(target)";
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(sql)) {
			for (MissionUpdate update : updates) {
				stmt.setInt(1, seasonId);
				stmt.setInt(2, playerId);
				stmt.setInt(3, update.missionId());
				stmt.setLong(4, update.cycleResetAt());
				stmt.setInt(5, update.amount());
				stmt.setInt(6, update.target());
				stmt.setInt(7, update.target());
				stmt.addBatch();
			}
			stmt.executeBatch();
			return true;
		} catch (SQLException e) {
			log.error("Could not record Battle Pass mission batch for player {}", playerId, e);
			return false;
		}
	}

	public static ClaimResult claimAndAddXp(int seasonId, int playerId, int missionId, long cycleResetAt,
		int xpReward, int requiredXp, int tierCount) {
		String insertProgress = "INSERT IGNORE INTO battle_pass_progress "
			+ "(season_id, player_id, current_level, current_xp, premium_unlocked, updated_at) "
			+ "VALUES (?, ?, 1, 0, 0, CURRENT_TIMESTAMP)";
		String selectMission = "SELECT progress, target, claimed, cycle_reset_at FROM battle_pass_mission_progress "
			+ "WHERE season_id=? AND player_id=? AND mission_id=? FOR UPDATE";
		String selectProgress = "SELECT current_level, current_xp FROM battle_pass_progress "
			+ "WHERE season_id=? AND player_id=? FOR UPDATE";
		String claimMission = "UPDATE battle_pass_mission_progress SET claimed=1 "
			+ "WHERE season_id=? AND player_id=? AND mission_id=? AND cycle_reset_at=? AND claimed=0";
		String updateProgress = "UPDATE battle_pass_progress SET current_level=?, current_xp=?, updated_at=CURRENT_TIMESTAMP "
			+ "WHERE season_id=? AND player_id=?";

		try (Connection con = DatabaseFactory.getConnection()) {
			con.setAutoCommit(false);
			try {
				try (PreparedStatement stmt = con.prepareStatement(insertProgress)) {
					stmt.setInt(1, seasonId);
					stmt.setInt(2, playerId);
					stmt.executeUpdate();
				}

				int missionProgress;
				int missionTarget;
				boolean claimed;
				long storedCycle;
				try (PreparedStatement stmt = con.prepareStatement(selectMission)) {
					stmt.setInt(1, seasonId);
					stmt.setInt(2, playerId);
					stmt.setInt(3, missionId);
					try (ResultSet rs = stmt.executeQuery()) {
						if (!rs.next()) {
							con.rollback();
							return ClaimResult.NOT_FOUND;
						}
						missionProgress = rs.getInt("progress");
						missionTarget = rs.getInt("target");
						claimed = rs.getBoolean("claimed");
						storedCycle = rs.getLong("cycle_reset_at");
					}
				}
				if (storedCycle != cycleResetAt) {
					con.rollback();
					return ClaimResult.EXPIRED;
				}
				if (claimed) {
					con.rollback();
					return ClaimResult.ALREADY_CLAIMED;
				}
				if (missionProgress < missionTarget) {
					con.rollback();
					return ClaimResult.NOT_READY;
				}

				int currentLevel;
				int currentXp;
				try (PreparedStatement stmt = con.prepareStatement(selectProgress)) {
					stmt.setInt(1, seasonId);
					stmt.setInt(2, playerId);
					try (ResultSet rs = stmt.executeQuery()) {
						if (!rs.next()) {
							con.rollback();
							return ClaimResult.ERROR;
						}
						currentLevel = rs.getInt("current_level");
						currentXp = rs.getInt("current_xp");
					}
				}

				long accumulatedXp = (long) currentXp + xpReward;
				while (accumulatedXp >= requiredXp && currentLevel < tierCount) {
					accumulatedXp -= requiredXp;
					currentLevel++;
				}
				if (currentLevel >= tierCount)
					accumulatedXp = Math.min(accumulatedXp, requiredXp);

				try (PreparedStatement stmt = con.prepareStatement(claimMission)) {
					stmt.setInt(1, seasonId);
					stmt.setInt(2, playerId);
					stmt.setInt(3, missionId);
					stmt.setLong(4, cycleResetAt);
					if (stmt.executeUpdate() != 1) {
						con.rollback();
						return ClaimResult.ERROR;
					}
				}
				try (PreparedStatement stmt = con.prepareStatement(updateProgress)) {
					stmt.setInt(1, currentLevel);
					stmt.setInt(2, (int) accumulatedXp);
					stmt.setInt(3, seasonId);
					stmt.setInt(4, playerId);
					if (stmt.executeUpdate() != 1) {
						con.rollback();
						return ClaimResult.ERROR;
					}
				}
				con.commit();
				return ClaimResult.SUCCESS;
			} catch (SQLException | RuntimeException e) {
				con.rollback();
				throw e;
			} finally {
				con.setAutoCommit(true);
			}
		} catch (SQLException e) {
			log.error("Could not claim Battle Pass mission {} for player {}", missionId, playerId, e);
			return ClaimResult.ERROR;
		}
	}

	public enum ClaimResult {
		SUCCESS,
		NOT_FOUND,
		NOT_READY,
		ALREADY_CLAIMED,
		EXPIRED,
		ERROR
	}

	public record MissionProgress(int progress, boolean claimed) {
	}

	public record MissionUpdate(int missionId, long cycleResetAt, int target, int amount) {
	}
}
