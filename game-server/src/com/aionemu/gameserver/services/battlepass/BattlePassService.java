package com.aionemu.gameserver.services.battlepass;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.dao.BattlePassClaimDAO;
import com.aionemu.gameserver.dao.BattlePassProgressDAO;
import com.aionemu.gameserver.dao.BattlePassProgressDAO.Progress;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.RequestResponseHandler;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUESTION_WINDOW;
import com.aionemu.gameserver.services.item.ItemService;
import com.aionemu.gameserver.utils.PacketSendUtility;

public final class BattlePassService {

	private static final Logger log = LoggerFactory.getLogger(BattlePassService.class);
	private static final Path CONFIG_PATH = Path.of("./data/static_data/battle_pass/battle_pass.properties");
	private static final int REQUEST_MASK = 0xFFFF0000;
	private static final int CLAIM_MAGIC = 0xB5010000;
	private static final int SYNC_MAGIC = 0xB5020000;
	private static final int PURCHASE_PREMIUM_MAGIC = 0xB5030000;
	private static final int MISSION_CLAIM_MAGIC = 0xB5040000;
	private static final int PREMIUM_PURCHASE_QUESTION_ID = 906491;
	private static final int TIER_COUNT = 50;
	private static final int TIERS_PER_SYNC_CHUNK = 10;

	private BattlePassService() {
	}

	public static boolean isBattlePassRequest(int value) {
		int action = value & REQUEST_MASK;
		return action == CLAIM_MAGIC || action == SYNC_MAGIC || action == PURCHASE_PREMIUM_MAGIC
			|| action == MISSION_CLAIM_MAGIC;
	}

	public static void handleRequest(Player player, int value) {
		if (player == null)
			return;

		Properties config = loadConfig();
		if (config == null) {
			if ((value & REQUEST_MASK) == SYNC_MAGIC)
				send(player, "#BP1|D");
			send(player, "Battle Pass indisponivel: configuracao do servidor nao foi carregada.");
			return;
		}
		if ((value & REQUEST_MASK) == SYNC_MAGIC) {
			sendSync(player, config);
			return;
		}
		if ((value & REQUEST_MASK) == PURCHASE_PREMIUM_MAGIC) {
			requestPremiumPurchase(player, config);
			return;
		}
		if ((value & REQUEST_MASK) == MISSION_CLAIM_MAGIC) {
			ActiveSeason season = readActiveSeason(config);
			if (season == null) {
				send(player, "Battle Pass esta desativado ou configurado incorretamente.");
				return;
			}
			BattlePassMissionService.claim(player, value & 0xFFFF, season);
			sendSync(player, config);
			return;
		}
		handleClaim(player, value, config);
		sendSync(player, config);
	}

	private static void requestPremiumPurchase(Player player, Properties config) {
		if (!Boolean.parseBoolean(config.getProperty("enabled", "false"))) {
			send(player, "Battle Pass esta desativado.");
			return;
		}

		final int seasonId = readPositiveInt(config, "season.id", 0);
		final long price = readPositiveLong(config, "premium.price.kinah", 0);
		if (seasonId == 0 || price == 0) {
			log.warn("Battle Pass Premium purchase configuration is invalid");
			send(player, "Compra do Passe Premium esta configurada incorretamente.");
			return;
		}

		Progress progress = loadProgress(player, seasonId);
		if (progress == null)
			return;
		if (progress.premiumUnlocked()) {
			send(player, "Passe Premium ja esta ativo nesta temporada.");
			sendSync(player, config);
			return;
		}

		RequestResponseHandler<Creature> responseHandler = new RequestResponseHandler<Creature>(null) {
			@Override
			public void acceptRequest(Creature requester, Player responder) {
				Properties latestConfig = loadConfig();
				if (latestConfig == null) {
					send(responder, "Battle Pass indisponivel: configuracao do servidor nao foi carregada.");
					return;
				}
				int latestSeasonId = readPositiveInt(latestConfig, "season.id", 0);
				long latestPrice = readPositiveLong(latestConfig, "premium.price.kinah", 0);
				if (!Boolean.parseBoolean(latestConfig.getProperty("enabled", "false")) ||
					latestSeasonId != seasonId || latestPrice != price) {
					send(responder, "A temporada ou o preco do Passe Premium mudou. Clique em Comprar Premium novamente.");
					sendSync(responder, latestConfig);
					return;
				}

				handlePremiumPurchase(responder, latestConfig);
				sendSync(responder, latestConfig);
			}
		};

		if (player.getResponseRequester().putRequest(PREMIUM_PURCHASE_QUESTION_ID, responseHandler)) {
			PacketSendUtility.sendPacket(player,
				new SM_QUESTION_WINDOW(PREMIUM_PURCHASE_QUESTION_ID, 0, 0, String.valueOf(price)));
		} else {
			send(player, "Ja existe uma confirmacao de compra do Passe Premium aberta.");
		}
	}

	private static void handlePremiumPurchase(Player player, Properties config) {
		if (!Boolean.parseBoolean(config.getProperty("enabled", "false"))) {
			send(player, "Battle Pass esta desativado.");
			return;
		}

		int seasonId = readPositiveInt(config, "season.id", 0);
		long price = readPositiveLong(config, "premium.price.kinah", 0);
		if (seasonId == 0 || price == 0) {
			log.warn("Battle Pass Premium purchase configuration is invalid");
			send(player, "Compra do Passe Premium esta configurada incorretamente.");
			return;
		}

		Progress progress = loadProgress(player, seasonId);
		if (progress == null)
			return;
		if (progress.premiumUnlocked()) {
			send(player, "Passe Premium ja esta ativo nesta temporada.");
			return;
		}
		if (!player.getInventory().tryDecreaseKinah(price)) {
			send(player, "Kinah insuficiente para desbloquear o Passe Premium. Preco: " + price + ".");
			return;
		}

		try {
			if (!BattlePassProgressDAO.update(seasonId, player.getObjectId(), progress.currentLevel(),
				progress.currentXp(), true)) {
				player.getInventory().increaseKinah(price);
				send(player, "Nao foi possivel ativar o Passe Premium; o Kinah foi devolvido.");
				return;
			}
			send(player, "Passe Premium desbloqueado por " + price + " Kinah.");
			log.info("Battle Pass season {} Premium unlocked for player {} ({}) for {} Kinah",
				seasonId, player.getName(), player.getObjectId(), price);
		} catch (RuntimeException e) {
			player.getInventory().increaseKinah(price);
			log.error("Could not unlock Battle Pass Premium for player " + player.getObjectId(), e);
			send(player, "Falha interna ao ativar o Passe Premium; o Kinah foi devolvido.");
		}
	}

	private static void handleClaim(Player player, int value, Properties config) {
		boolean premium = (value & 0x100) != 0;
		int level = value & 0xFF;
		String track = premium ? "premium" : "free";

		if (!Boolean.parseBoolean(config.getProperty("enabled", "false"))) {
			send(player, "Battle Pass esta desativado.");
			return;
		}

		int seasonId = readPositiveInt(config, "season.id", 0);
		if (seasonId == 0 || level == 0 || level > TIER_COUNT) {
			send(player, "Temporada do Battle Pass configurada incorretamente.");
			return;
		}
		Progress progress = loadProgress(player, seasonId);
		if (progress == null)
			return;
		if (level > progress.currentLevel()) {
			send(player, "Recompensa do Battle Pass ainda esta bloqueada.");
			return;
		}
		if (premium && !progress.premiumUnlocked()) {
			send(player, "Passe Premium ainda nao esta desbloqueado.");
			return;
		}

		Reward reward = readReward(config, track, level);
		if (reward == null || DataManager.ITEM_DATA.getItemTemplate(reward.itemId()) == null) {
			log.warn("Invalid Battle Pass reward configuration for {} level {}", track, level);
			send(player, "Recompensa do Battle Pass esta configurada incorretamente.");
			return;
		}

		int playerId = player.getObjectId();
		if (!BattlePassClaimDAO.reserve(seasonId, playerId, track, level, reward.itemId(), reward.quantity())) {
			send(player, "Esta recompensa do Battle Pass ja foi coletada.");
			return;
		}

		try {
			long remaining = ItemService.addItem(player, reward.itemId(), reward.quantity(), true);
			if (remaining != 0) {
				BattlePassClaimDAO.release(seasonId, playerId, track, level);
				send(player, "Nao foi possivel entregar a recompensa do Battle Pass.");
				return;
			}
			send(player, "Battle Pass: recompensa " + track + " nivel " + level + " entregue.");
			log.info("Battle Pass season {} delivered {} level {} (item {} x{}) to player {} ({})",
				seasonId, track, level, reward.itemId(), reward.quantity(), player.getName(), playerId);
		} catch (RuntimeException e) {
			BattlePassClaimDAO.release(seasonId, playerId, track, level);
			log.error("Could not deliver Battle Pass reward to player " + playerId, e);
			send(player, "Falha interna ao entregar a recompensa do Battle Pass.");
		}
	}

	private static void sendSync(Player player, Properties config) {
		if (!Boolean.parseBoolean(config.getProperty("enabled", "false"))) {
			send(player, "#BP1|D");
			return;
		}
		int seasonId = readPositiveInt(config, "season.id", 0);
		int requiredXp = readPositiveInt(config, "required.xp", 0);
		long premiumPrice = readPositiveLong(config, "premium.price.kinah", 0);
		if (seasonId == 0 || requiredXp == 0 || premiumPrice == 0) {
			log.warn("Battle Pass sync configuration is invalid");
			send(player, "#BP1|D");
			return;
		}
		Progress progress = loadProgress(player, seasonId);
		if (progress == null)
			return;
		int currentLevel = progress.currentLevel();
		int currentXp = progress.currentXp();
		boolean premiumUnlocked = progress.premiumUnlocked();
		if (currentLevel < 1 || currentLevel > TIER_COUNT || currentXp < 0 || currentXp > requiredXp) {
			log.warn("Battle Pass progress is invalid for player {} in season {}", player.getObjectId(), seasonId);
			send(player, "#BP1|D");
			return;
		}

		Set<String> claimed = BattlePassClaimDAO.loadClaimed(seasonId, player.getObjectId());
		int chunkCount = (TIER_COUNT + TIERS_PER_SYNC_CHUNK - 1) / TIERS_PER_SYNC_CHUNK;
		for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
			int firstLevel = chunkIndex * TIERS_PER_SYNC_CHUNK + 1;
			int lastLevel = Math.min(firstLevel + TIERS_PER_SYNC_CHUNK - 1, TIER_COUNT);
			StringBuilder message = new StringBuilder(512);
			message.append("#BP1|C|").append(seasonId).append('|').append(currentLevel)
				.append('|').append(currentXp).append('|').append(requiredXp).append('|')
				.append(premiumUnlocked ? 1 : 0).append('|').append(premiumPrice)
				.append('|').append(TIER_COUNT).append('|').append(chunkIndex + 1)
				.append('|').append(chunkCount).append('|').append(firstLevel);
			for (int level = firstLevel; level <= lastLevel; level++) {
				Reward free = readReward(config, "free", level);
				Reward premium = readReward(config, "premium", level);
				if (free == null || premium == null) {
					log.warn("Battle Pass sync reward configuration is invalid at level {}", level);
					send(player, "#BP1|D");
					return;
				}
				message.append('|').append(level)
					.append('|').append(free.itemId()).append('|').append(free.quantity())
					.append('|').append(claimed.contains("free:" + level) ? 1 : 0)
					.append('|').append(premium.itemId()).append('|').append(premium.quantity())
					.append('|').append(claimed.contains("premium:" + level) ? 1 : 0);
			}
			PacketSendUtility.sendMessage(player, message.toString());
		}
		BattlePassMissionService.sendSync(player, new ActiveSeason(seasonId, requiredXp));
	}

	static ActiveSeason loadActiveSeason() {
		Properties config = loadConfig();
		return config == null ? null : readActiveSeason(config);
	}

	private static ActiveSeason readActiveSeason(Properties config) {
		if (!Boolean.parseBoolean(config.getProperty("enabled", "false")))
			return null;
		int seasonId = readPositiveInt(config, "season.id", 0);
		int requiredXp = readPositiveInt(config, "required.xp", 0);
		return seasonId > 0 && requiredXp > 0 ? new ActiveSeason(seasonId, requiredXp) : null;
	}

	private static Progress loadProgress(Player player, int seasonId) {
		Progress progress = BattlePassProgressDAO.loadOrCreate(seasonId, player.getObjectId());
		if (progress == null)
			send(player, "Battle Pass indisponivel: nao foi possivel carregar seu progresso.");
		return progress;
	}

	private static Properties loadConfig() {
		Properties properties = new Properties();
		try (InputStream input = Files.newInputStream(CONFIG_PATH)) {
			properties.load(input);
			return properties;
		} catch (IOException e) {
			log.error("Could not load Battle Pass config from " + CONFIG_PATH, e);
			return null;
		}
	}

	private static Reward readReward(Properties config, String track, int level) {
		String value = config.getProperty("reward." + track + "." + level);
		if (value == null)
			return null;
		String[] parts = value.split(",", -1);
		if (parts.length != 2)
			return null;
		try {
			int itemId = Integer.parseInt(parts[0].trim());
			long quantity = Long.parseLong(parts[1].trim());
			return itemId > 0 && quantity > 0 && quantity <= 0xFFFFFFFFL
				? new Reward(itemId, quantity) : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static int readPositiveInt(Properties config, String key, int fallback) {
		try {
			int value = Integer.parseInt(config.getProperty(key, Integer.toString(fallback)).trim());
			return Math.max(value, 0);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static long readPositiveLong(Properties config, String key, long fallback) {
		try {
			long value = Long.parseLong(config.getProperty(key, Long.toString(fallback)).trim());
			return Math.max(value, 0);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static void send(Player player, String message) {
		PacketSendUtility.sendMessage(player, message);
	}

	private record Reward(int itemId, long quantity) {
	}

	static record ActiveSeason(int id, int requiredXp) {
	}
}
