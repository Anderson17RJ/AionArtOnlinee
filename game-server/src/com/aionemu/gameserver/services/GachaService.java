package com.aionemu.gameserver.services;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import com.aionemu.gameserver.configs.main.EventsConfig;
import com.aionemu.gameserver.dao.GachaPityDAO;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.services.item.ItemService;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.idfactory.IDFactory;

/** One coin per attempt; the rare counter belongs to the character and survives restarts. */
public final class GachaService {

	public static final int NPC_ID = 832866;
	private static final int ONE_PULL_OPTION = 188053863;
	private static final int TEN_PULL_OPTION = 188053865;
	private static final long SESSION_MILLIS = 5 * 60 * 1000L;
	private static final Map<Integer, Selection> SELECTIONS = new ConcurrentHashMap<>();

	private GachaService() {
	}

	public static void open(Player player, Npc npc) {
		if (npc.getNpcId() != NPC_ID || !PositionUtil.isInTalkRange(player, npc))
			return;
		if (!isConfigured()) {
			PacketSendUtility.sendMessage(player, "Gacha is unavailable: check its item IDs and pity limit.");
			return;
		}
		Integer pity = GachaPityDAO.load(player.getObjectId());
		if (pity == null) {
			PacketSendUtility.sendMessage(player, "Gacha is temporarily unavailable.");
			return;
		}
		String html;
		try {
			html = Files.readString(Path.of("./data/static_data/HTML/gacha.xhtml"));
		} catch (IOException e) {
			PacketSendUtility.sendMessage(player, "Gacha menu is unavailable.");
			return;
		}
		long now = System.currentTimeMillis();
		SELECTIONS.entrySet().removeIf(entry -> entry.getValue().expiresAt < now || entry.getValue().playerId == player.getObjectId());
		int messageId = IDFactory.getInstance().nextId();
		SELECTIONS.put(messageId, new Selection(player.getObjectId(), npc.getObjectId(), now + SESSION_MILLIS));
		HTMLService.sendData(player, messageId, html.replace("%pity%", String.valueOf(pity)).replace("%limit%", String.valueOf(EventsConfig.GACHA_PITY_LIMIT)));
	}

	/** Returns true only for a response belonging to this service. */
	public static boolean handleResponse(Player player, int messageId, List<Integer> selectedItems) {
		Selection selection = SELECTIONS.remove(messageId);
		if (selection == null)
			return false;
		if (selection.playerId != player.getObjectId() || selection.expiresAt < System.currentTimeMillis())
			return true;
		if (!(player.getKnownList().getObject(selection.npcObjectId) instanceof Npc npc) || npc.getNpcId() != NPC_ID
			|| !PositionUtil.isInTalkRange(player, npc)) {
			PacketSendUtility.sendMessage(player, "Move closer to the gacha NPC and try again.");
			return true;
		}
		if (selectedItems.size() != 1 || selectedItems.getFirst() != ONE_PULL_OPTION && selectedItems.getFirst() != TEN_PULL_OPTION) {
			PacketSendUtility.sendMessage(player, "Select exactly one gacha option.");
			return true;
		}
		pull(player, selectedItems.getFirst() == ONE_PULL_OPTION ? 1 : 10);
		return true;
	}

	private static void pull(Player player, int count) {
		synchronized (player) {
			if (!isConfigured()) {
				PacketSendUtility.sendMessage(player, "Gacha is unavailable: check its item IDs and pity limit.");
				return;
			}
			Integer pity = GachaPityDAO.load(player.getObjectId());
			if (pity == null) {
				PacketSendUtility.sendMessage(player, "Gacha is temporarily unavailable.");
				return;
			}
			if (player.getInventory().getItemCountByItemId(EventsConfig.GACHA_COIN_ITEM_ID) < count) {
				PacketSendUtility.sendMessage(player, "You need " + count + " gacha coin(s).");
				return;
			}
			List<Integer> rewards = new ArrayList<>(count);
			int nextPity = pity;
			int rareCount = 0;
			int mythicCount = 0;
			for (int i = 0; i < count; i++) {
				int roll = ThreadLocalRandom.current().nextInt(10_000);
				boolean guaranteed = nextPity + 1 >= EventsConfig.GACHA_PITY_LIMIT;
				boolean mythic = guaranteed
					? ThreadLocalRandom.current().nextInt(100) < EventsConfig.GACHA_PITY_MYTHIC_CHANCE_PERCENT : roll < 50;
				boolean rare = guaranteed || roll < 200;
				if (mythic) {
					rewards.add(randomItem(EventsConfig.GACHA_MYTHIC_ITEM_IDS));
					nextPity = 0;
					mythicCount++;
				} else if (rare) {
					rewards.add(randomItem(EventsConfig.GACHA_RARE_ITEM_IDS));
					nextPity = 0;
					rareCount++;
				} else {
					rewards.add(randomItem(roll < 2_000 ? EventsConfig.GACHA_UNCOMMON_ITEM_IDS : EventsConfig.GACHA_COMMON_ITEM_IDS));
					nextPity++;
				}
			}
			if (!player.getInventory().decreaseByItemId(EventsConfig.GACHA_COIN_ITEM_ID, count)) {
				PacketSendUtility.sendMessage(player, "You no longer have enough gacha coins.");
				return;
			}
			if (!GachaPityDAO.save(player.getObjectId(), nextPity)) {
				ItemService.addItem(player, EventsConfig.GACHA_COIN_ITEM_ID, count, true);
				PacketSendUtility.sendMessage(player, "Gacha is temporarily unavailable; your coins were returned.");
				return;
			}
			for (int itemId : rewards)
				ItemService.addItem(player, itemId, 1, true);
			PacketSendUtility.sendMessage(player, "Gacha: " + count + " reward(s), " + rareCount + " rare, " + mythicCount + " mythic. Pity: " + nextPity + "/"
				+ EventsConfig.GACHA_PITY_LIMIT + ".");
		}
	}

	private static boolean isConfigured() {
		return EventsConfig.GACHA_PITY_LIMIT > 0 && EventsConfig.GACHA_PITY_MYTHIC_CHANCE_PERCENT >= 0
			&& EventsConfig.GACHA_PITY_MYTHIC_CHANCE_PERCENT <= 100 && EventsConfig.GACHA_COIN_ITEM_ID > 0
			&& DataManager.ITEM_DATA.getItemTemplate(EventsConfig.GACHA_COIN_ITEM_ID) != null
			&& validItems(EventsConfig.GACHA_COMMON_ITEM_IDS) && validItems(EventsConfig.GACHA_UNCOMMON_ITEM_IDS)
			&& validItems(EventsConfig.GACHA_RARE_ITEM_IDS) && validItems(EventsConfig.GACHA_MYTHIC_ITEM_IDS);
	}

	private static boolean validItems(int[] ids) {
		if (ids == null || ids.length == 0)
			return false;
		for (int id : ids) {
			if (id <= 0 || DataManager.ITEM_DATA.getItemTemplate(id) == null)
				return false;
		}
		return true;
	}

	private static int randomItem(int[] ids) {
		return ids[ThreadLocalRandom.current().nextInt(ids.length)];
	}

	private record Selection(int playerId, int npcObjectId, long expiresAt) {
	}
}
