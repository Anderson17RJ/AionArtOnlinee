package ai.events;

import com.aionemu.gameserver.ai.AIName;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.services.GachaService;

import ai.GeneralNpcAI;

@AIName("gacha_npc")
public class GachaNpcAI extends GeneralNpcAI {

	public GachaNpcAI(Npc owner) {
		super(owner);
	}

	@Override
	protected void handleDialogStart(Player player) {
		GachaService.open(player, getOwner());
	}
}
