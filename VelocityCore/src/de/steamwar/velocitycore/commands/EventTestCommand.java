/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.velocitycore.commands;

import de.steamwar.command.SWCommand;
import de.steamwar.command.TypeMapper;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Message;
import de.steamwar.messages.PlayerChatter;
import de.steamwar.sql.Event;
import de.steamwar.sql.EventFight;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.Team;
import de.steamwar.sql.UserPerm;
import de.steamwar.velocitycore.ArenaMode;
import de.steamwar.velocitycore.ServerStarter;
import net.kyori.adventure.text.event.ClickEvent;

import java.util.List;

@Linked
public class EventTestCommand extends SWCommand {

    public EventTestCommand() {
        super("eventtest", UserPerm.MODERATION);
    }

    @Register(description = "EVENTTEST_USAGE")
    public void test(PlayerChatter sender, Event event, @Min(intValue = 1) @OptionalValue("1") @ErrorMessage("EVENTTEST_UNKNOWN_FIGHT") int fightNumber) {
        List<EventFight> fights = EventFight.getEvent(event.getEventID());
        if (fights.isEmpty()) {
            sender.system("EVENTTEST_NO_FIGHTS", event.getEventName());
            return;
        }

        if (fightNumber > fights.size()) {
            sender.system("EVENTTEST_UNKNOWN_FIGHT");
            return;
        }

        if (fightNumber == 1) {
            checkFights(sender, fights);
        }

        EventFight fight = fights.get(fightNumber - 1);
        GameModeConfig<String, String> mode = ArenaMode.getByInternal(fight.getSpielmodus());
        String map = mode == null ? null : mode.convertToRealMapName(fight.getMap());
        if (map == null) {
            sender.system("EVENTTEST_FIGHT_SKIPPED", fightNumber);
        } else {
            Team blue = Team.byId(fight.getTeamBlue());
            Team red = Team.byId(fight.getTeamRed());
            sender.system("EVENTTEST_STARTING", fightNumber, fights.size(), blue.getTeamColor(), blue.getTeamKuerzel(), red.getTeamColor(), red.getTeamKuerzel(), mode.GameName, map);
            new ServerStarter().test(mode, map, sender.getPlayer()).start();
        }

        if (fightNumber < fights.size()) {
            sender.system("EVENTTEST_NEXT", new Message("EVENTTEST_NEXT_HOVER"), ClickEvent.runCommand("/eventtest " + event.getEventName() + " " + (fightNumber + 1)), fightNumber + 1);
        } else {
            sender.system("EVENTTEST_DONE");
        }
    }

    private void checkFights(PlayerChatter sender, List<EventFight> fights) {
        boolean valid = true;
        for (int i = 0; i < fights.size(); i++) {
            EventFight fight = fights.get(i);
            GameModeConfig<String, String> mode = ArenaMode.getByInternal(fight.getSpielmodus());
            if (mode == null) {
                sender.system("EVENTTEST_UNKNOWN_MODE", i + 1, fight.getSpielmodus());
                valid = false;
            } else if (mode.convertToRealMapName(fight.getMap()) == null) {
                sender.system("EVENTTEST_UNKNOWN_MAP", i + 1, fight.getMap(), mode.GameName);
                valid = false;
            }
        }

        if (valid) {
            sender.system("EVENTTEST_CONFIG_VALID", fights.size());
        }
    }

    @ClassMapper(value = Event.class, local = true)
    public TypeMapper<Event> eventMapper() {
        return EventCommand.eventTypeMapper();
    }
}
