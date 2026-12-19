package com.aionemu.gameserver.services.battlepass;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.WeakHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.dao.BattlePassMissionDAO;
import com.aionemu.gameserver.dao.BattlePassMissionDAO.ClaimResult;
import com.aionemu.gameserver.dao.BattlePassMissionDAO.MissionProgress;
import com.aionemu.gameserver.dao.BattlePassMissionDAO.MissionUpdate;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.npc.NpcRating;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.time.ServerTime;
import com.aionemu.gameserver.world.WorldMapInstance;

public final class BattlePassMissionService {

	private static final Logger log = LoggerFactory.getLogger(BattlePassMissionService.class);
	private static final Path CONFIG_PATH = Path.of("./data/static_data/battle_pass/battle_pass_missions.properties");
	private static final LocalTime RESET_TIME = LocalTime.of(9, 0);
	private static final DayOfWeek WEEKLY_RESET_DAY = DayOfWeek.MONDAY;
	private static final int TIER_COUNT = 50;
	private static final int MISSION_SYNC_CHUNK_SIZE = 5;
	private static final int MISSION_CATEGORY_CAPACITY = 20;
	private static final Map<WorldMapInstance, Set<Integer>> COMPLETED_DUNGEON_RUNS = new WeakHashMap<>();

	private static volatile MissionConfig cachedConfig = new MissionConfig(-1, Collections.emptyList());

	private BattlePassMissionService() {
	}

	public static void onPveKill(Player player, Npc victim) {
		if (player == null || victim == null || player.isDead())
			return;
		BattlePassService.ActiveSeason season = BattlePassService.loadActiveSeason();
		if (season == null)
			return;
		Map<MissionEvent, Integer> events = new EnumMap<>(MissionEvent.class);
		events.put(MissionEvent.KILL_MOB, 1);
		if (isDungeonCompletion(player, victim))
			events.put(MissionEvent.COMPLETE_DUNGEON, 1);
		recordEvents(player.getObjectId(), season, events);
	}

	public static void onPvpKill(Player player) {
		recordEvent(player, MissionEvent.KILL_PLAYER, 1);
	}

	public static void onAbyssPointsEarned(Player player, int amount) {
		recordEvent(player, MissionEvent.EARN_ABYSS_POINTS, amount);
	}

	public static void onGloryPointsEarned(int playerId, int amount) {
		if (playerId <= 0 || amount <= 0)
			return;
		BattlePassService.ActiveSeason season = BattlePassService.loadActiveSeason();
		if (season != null)
			recordEvents(playerId, season, Collections.singletonMap(MissionEvent.EARN_GLORY_POINTS, amount));
	}

	public static void onCraftCompleted(Player player) {
		recordEvent(player, MissionEvent.CRAFT_ITEM, 1);
	}

	public static void onKinahEarned(Player player, long amount) {
		recordEvent(player, MissionEvent.EARN_KINAH, (int) Math.min(amount, Integer.MAX_VALUE));
	}

	private static void recordEvent(Player player, MissionEvent event, int amount) {
		if (player == null || amount <= 0)
			return;
		BattlePassService.ActiveSeason season = BattlePassService.loadActiveSeason();
		if (season != null)
			recordEvents(player.getObjectId(), season, Collections.singletonMap(event, amount));
	}

	private static void recordEvents(int playerId, BattlePassService.ActiveSeason season, Map<MissionEvent, Integer> events) {
		List<MissionUpdate> updates = new ArrayList<>();
		for (MissionDefinition mission : loadConfig().missions()) {
			Integer amount = events.get(mission.event());
			if (amount == null || amount <= 0)
				continue;
			updates.add(new MissionUpdate(mission.id(),
				cycleResetAt(mission.category(), season.id()), mission.target(), amount));
		}
		BattlePassMissionDAO.recordProgressBatch(season.id(), playerId, updates);
	}

	private static boolean isDungeonCompletion(Player player, Npc victim) {
		if (!victim.getPosition().isInstanceMap() || victim.getRating() != NpcRating.LEGENDARY)
			return false;
		WorldMapInstance instance = victim.getPosition().getWorldMapInstance();
		synchronized (COMPLETED_DUNGEON_RUNS) {
			return COMPLETED_DUNGEON_RUNS
				.computeIfAbsent(instance, ignored -> new HashSet<>())
				.add(player.getObjectId());
		}
	}

	public static void sendSync(Player player, BattlePassService.ActiveSeason season) {
		if (player == null || season == null)
			return;
		List<MissionDefinition> missions = loadConfig().missions();
		for (MissionCategory category : MissionCategory.values()) {
			List<MissionDefinition> categoryMissions = missions.stream()
				.filter(m -> m.category() == category)
				.sorted(Comparator.comparingInt(MissionDefinition::id))
				.toList();
			int chunkCount = Math.max(1, (categoryMissions.size() + MISSION_SYNC_CHUNK_SIZE - 1) / MISSION_SYNC_CHUNK_SIZE);
			for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
				int from = chunkIndex * MISSION_SYNC_CHUNK_SIZE;
				int to = Math.min(from + MISSION_SYNC_CHUNK_SIZE, categoryMissions.size());
				StringBuilder body = new StringBuilder(512);
				int actualCount = 0;
				for (MissionDefinition mission : categoryMissions.subList(from, to)) {
					long resetAt = cycleResetAt(category, season.id());
					MissionProgress progress = BattlePassMissionDAO.loadOrCreate(season.id(), player.getObjectId(),
						mission.id(), resetAt, mission.target());
					if (progress == null)
						continue;
					body.append('|').append(mission.id())
						.append('|').append(progress.progress())
						.append('|').append(mission.target())
						.append('|').append(mission.xp())
						.append('|').append(progress.claimed() ? 1 : 0)
						.append('|').append(mission.event().code())
						.append('|').append(sanitize(mission.title()));
					actualCount++;
				}
				String message = "#BP1|M|" + category.code() + '|' + chunkIndex + '|' + chunkCount + '|' + actualCount + body;
				PacketSendUtility.sendMessage(player, message);
			}
		}
	}

	public static void claim(Player player, int missionId, BattlePassService.ActiveSeason season) {
		if (player == null || season == null)
			return;
		MissionDefinition mission = loadConfig().missions().stream()
			.filter(m -> m.id() == missionId)
			.findFirst().orElse(null);
		if (mission == null) {
			send(player, "Missao do Battle Pass nao encontrada.");
			return;
		}

		long resetAt = cycleResetAt(mission.category(), season.id());
		if (BattlePassMissionDAO.loadOrCreate(season.id(), player.getObjectId(), mission.id(), resetAt, mission.target()) == null) {
			send(player, "Nao foi possivel carregar o progresso desta missao.");
			return;
		}
		ClaimResult result = BattlePassMissionDAO.claimAndAddXp(season.id(), player.getObjectId(), mission.id(), resetAt,
			mission.xp(), season.requiredXp(), TIER_COUNT);
		switch (result) {
			case SUCCESS -> send(player, "Missao concluida: +" + mission.xp() + " XP do Passe.");
			case NOT_READY -> send(player, "Esta missao ainda esta em progresso.");
			case ALREADY_CLAIMED -> send(player, "A recompensa desta missao ja foi resgatada.");
			case EXPIRED -> send(player, "O ciclo desta missao foi renovado. Abra a aba novamente.");
			case NOT_FOUND, ERROR -> send(player, "Nao foi possivel resgatar a recompensa desta missao.");
		}
	}

	private static MissionConfig loadConfig() {
		long modifiedAt;
		try {
			modifiedAt = Files.getLastModifiedTime(CONFIG_PATH).toMillis();
		} catch (IOException e) {
			log.error("Could not inspect Battle Pass mission config " + CONFIG_PATH, e);
			return cachedConfig;
		}
		MissionConfig current = cachedConfig;
		if (current.modifiedAt() == modifiedAt)
			return current;
		synchronized (BattlePassMissionService.class) {
			current = cachedConfig;
			if (current.modifiedAt() == modifiedAt)
				return current;
			Properties properties = new Properties();
			try (InputStream input = Files.newInputStream(CONFIG_PATH)) {
				properties.load(input);
				List<MissionDefinition> missions = parseMissions(properties);
				cachedConfig = new MissionConfig(modifiedAt, List.copyOf(missions));
				log.info("Loaded {} Battle Pass missions", missions.size());
				return cachedConfig;
			} catch (IOException | RuntimeException e) {
				log.error("Could not load Battle Pass mission config from " + CONFIG_PATH, e);
				return current;
			}
		}
	}

	private static List<MissionDefinition> parseMissions(Properties properties) {
		List<MissionDefinition> missions = new ArrayList<>();
		String[] ids = properties.getProperty("mission.ids", "").split(",");
		for (String rawId : ids) {
			if (rawId.isBlank())
				continue;
			int id = Integer.parseInt(rawId.trim());
			String prefix = "mission." + id + ".";
			MissionCategory category = MissionCategory.valueOf(properties.getProperty(prefix + "category").trim().toUpperCase(Locale.ROOT));
			MissionEvent event = MissionEvent.valueOf(properties.getProperty(prefix + "event").trim().toUpperCase(Locale.ROOT));
			int target = Integer.parseInt(properties.getProperty(prefix + "target").trim());
			int xp = Integer.parseInt(properties.getProperty(prefix + "xp").trim());
			String title = properties.getProperty(prefix + "title", "Missao " + id).trim();
			if (id <= 0 || id > 0xFFFF || target <= 0 || xp <= 0 || title.isEmpty())
				throw new IllegalArgumentException("Invalid Battle Pass mission " + id);
			missions.add(new MissionDefinition(id, category, event, target, xp, title));
		}
		for (MissionCategory category : MissionCategory.values()) {
			long count = missions.stream().filter(mission -> mission.category() == category).count();
			if (count > MISSION_CATEGORY_CAPACITY)
				throw new IllegalArgumentException("Battle Pass category " + category + " exceeds " + MISSION_CATEGORY_CAPACITY + " missions");
		}
		return missions;
	}

	private static long cycleResetAt(MissionCategory category, int seasonId) {
		if (category == MissionCategory.SEASON)
			return seasonId;
		ZonedDateTime now = ServerTime.now();
		ZonedDateTime reset = now.with(RESET_TIME);
		if (category == MissionCategory.DAILY) {
			if (!now.isBefore(reset))
				reset = reset.plusDays(1);
		} else {
			reset = reset.with(TemporalAdjusters.nextOrSame(WEEKLY_RESET_DAY));
			if (!now.isBefore(reset))
				reset = reset.plusWeeks(1);
		}
		return reset.toInstant().toEpochMilli();
	}

	private static String sanitize(String text) {
		return text.replace('|', '/').replace('\n', ' ').replace('\r', ' ');
	}

	private static void send(Player player, String message) {
		PacketSendUtility.sendMessage(player, message);
	}

	private enum MissionCategory {
		DAILY('D'),
		WEEKLY('W'),
		SEASON('S');

		private final char code;

		MissionCategory(char code) {
			this.code = code;
		}

		public char code() {
			return code;
		}
	}

	private enum MissionEvent {
		KILL_MOB(0),
		COMPLETE_DUNGEON(1),
		KILL_PLAYER(2),
		EARN_ABYSS_POINTS(3),
		EARN_GLORY_POINTS(4),
		CRAFT_ITEM(5),
		EARN_KINAH(6);

		private final int code;

		MissionEvent(int code) {
			this.code = code;
		}

		public int code() {
			return code;
		}
	}

	private record MissionDefinition(int id, MissionCategory category, MissionEvent event, int target, int xp, String title) {
	}

	private record MissionConfig(long modifiedAt, List<MissionDefinition> missions) {
	}
}
