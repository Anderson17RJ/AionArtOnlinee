package com.aionemu.gameserver.configs.main;

import java.util.Set;

import com.aionemu.commons.configuration.Property;

/**
 * @author Rolandas
 */
public class EventsConfig {

	@Property(key = "gameserver.event.service.disabled_events")
	public static Set<String> DISABLED_EVENTS;

	/**
	 * Event Upgrade Arcade
	 */
	@Property(key = "gameserver.event.arcade.enable", defaultValue = "false")
	public static boolean ENABLE_EVENT_ARCADE;

	@Property(key = "gameserver.event.arcade.resume_token", defaultValue = "3")
	public static int ARCADE_RESUME_TOKEN;

	/** NPC gacha. Item IDs and rates are provisional. */
	@Property(key = "gameserver.event.gacha.coin_item_id", defaultValue = "186000389")
	public static int GACHA_COIN_ITEM_ID;

	@Property(key = "gameserver.event.gacha.pity_limit", defaultValue = "50")
	public static int GACHA_PITY_LIMIT;

	@Property(key = "gameserver.event.gacha.common_item_ids", defaultValue = "188054169, 188054171")
	public static int[] GACHA_COMMON_ITEM_IDS;

	@Property(key = "gameserver.event.gacha.uncommon_item_ids", defaultValue = "188054170, 188054288")
	public static int[] GACHA_UNCOMMON_ITEM_IDS;

	@Property(key = "gameserver.event.gacha.rare_item_ids", defaultValue = "188052644, 188051103")
	public static int[] GACHA_RARE_ITEM_IDS;

	@Property(key = "gameserver.event.gacha.mythic_item_ids", defaultValue = "188052104, 188052390")
	public static int[] GACHA_MYTHIC_ITEM_IDS;

	@Property(key = "gameserver.event.gacha.pity_mythic_chance_percent", defaultValue = "25")
	public static int GACHA_PITY_MYTHIC_CHANCE_PERCENT;

	/**
	 * World Raid
	 */
	@Property(key = "gameserver.worldraid.enable", defaultValue = "true")
	public static boolean ENABLE_WORLDRAID;

	@Property(key = "gameserver.worldraid.use_spawn_msg", defaultValue = "true")
	public static boolean WORLDRAID_ENABLE_SPAWNMSG;

	/**
	 * Headhunting
	 */
	@Property(key = "gameserver.event.headhunting.enable", defaultValue = "false")
	public static boolean ENABLE_HEADHUNTING;

	@Property(key = "gameserver.event.headhunting.maps", defaultValue = "")
	public static Set<Integer> HEADHUNTING_MAPS;

	@Property(key = "gameserver.event.headhunting.consolation_prize_kills", defaultValue = "50")
	public static int HEADHUNTING_CONSOLATION_PRIZE_KILLS;

	/**
	 * Advent Calendar
	 */
	@Property(key = "gameserver.event.advent_calendar.enable", defaultValue = "false")
	public static boolean ENABLE_ADVENT_CALENDAR;
}
