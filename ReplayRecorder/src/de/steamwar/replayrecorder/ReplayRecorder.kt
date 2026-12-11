/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.replayrecorder

import de.steamwar.fight.ModularFightSystem
import de.steamwar.fight.event.FightSavedEvent
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.gamecore.config.WorldConfig
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.phase.PhaseFeature
import de.steamwar.network.packets.PacketHandler
import de.steamwar.network.packets.server.ChatRecordPacket
import de.steamwar.sql.SteamwarUser
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import java.util.logging.Level
import de.steamwar.sql.Fight as FightRecord

/**
 * Records the fights of the server: into a file from the preparation until the end, stored with the fight once it is
 * saved, and live to the spectate server of event fights.
 */
class ReplayRecorder : JavaPlugin(), Listener {

    /** Where the replays of saved fights are stored */
    private val storage = File(System.getProperty("replayStorage", "/mnt/storage/replays"))

    /** The recording of the last fight, written completely, until the fight is saved */
    private var finishedRecording: File? = null

    private lateinit var recording: FightRecording

    override fun onLoad() {
        ModularFightSystem.onStart(::start)
    }

    override fun onDisable() {
        // Closes the sinks of a fight that is still running, its recording is not stored
        if (::recording.isInitialized) recording.stopAll()
    }

    private fun start(fight: Fight) {
        // Recordings of a server that stopped during a fight are not stored
        WorldConfig.file(".").listFiles { file -> file.name.startsWith("recording") && file.name.endsWith(".recording") }
            ?.forEach { it.delete() }

        recording = FightRecording(fight, ReplayWriter(logger))
        fight.observers += recording

        // Bound before the listener: phase bindings stop in reverse order, the sinks still get what the listener
        // records when the fight ends
        fight.phases.bind(FightPhase.RECORDED, SinkFeature(::openRecordingFile) { sink, inTime ->
            sink as FileSink
            if (inTime && sink.completed) {
                finishedRecording = sink.file
            } else if (sink.completed) {
                // Given up just as it was finished
                sink.file.delete()
            }
        })
        val spectatePort = fight.event?.spectatePort ?: 0
        if (spectatePort != 0) fight.phases.bind(FightPhase.NOT_SPECTATE, SinkFeature({ LiveSink(spectatePort, logger) }))
        RecordingListener(fight, recording)

        fight.phases.listener(FightPhase.ALL, this)
        ChatRecorder(fight).register()
    }

    /**
     * Records into a sink while the fight is in the phases of the feature.
     */
    private inner class SinkFeature(
        private val open: () -> ReplaySink,
        private val stopped: (ReplaySink, Boolean) -> Unit = { _, _ -> },
    ) : PhaseFeature {
        private var sink: ReplaySink? = null

        override fun enable() {
            sink = try {
                open().also(recording::start)
            } catch (e: IOException) {
                logger.log(Level.WARNING, "Could not start recording", e)
                null
            }
        }

        override fun disable() {
            sink?.let { stopped(it, recording.stop(it)) }
            sink = null
        }
    }

    /**
     * Stores the recording as replay of the saved fight.
     */
    @EventHandler
    fun onFightSaved(event: FightSavedEvent) {
        // Only a recording that was written completely is stored
        val file = finishedRecording ?: return
        finishedRecording = null

        try {
            storage.mkdirs()
            Files.move(file.toPath(), File(storage, "${event.fightId}.replay").toPath())
            FightRecord.markReplayAvailable(event.fightId)
        } catch (e: IOException) {
            logger.log(Level.SEVERE, "Could not store the replay of fight ${event.fightId}", e)
            if (file.exists() && !file.delete()) logger.severe("Could not delete the recording $file")
        }
    }

    /**
     * Each recording has its own file, a recording that is given up late can not touch the next one. The recording of
     * a round that ended without being saved, like when a leader left during the preparation, is deleted.
     */
    private fun openRecordingFile(): ReplaySink {
        finishedRecording?.delete()
        finishedRecording = null
        return FileSink(WorldConfig.file("recording-${UUID.randomUUID()}.recording"), logger)
    }

    /**
     * Chat is handled by Velocity, which sends the messages written on this server here to be recorded. The packets
     * arrive off the main thread, they are recorded on it.
     */
    private inner class ChatRecorder(private val fight: Fight) : PacketHandler() {
        @Handler
        fun handleChatRecord(packet: ChatRecordPacket) {
            val user = SteamwarUser.byId(packet.playerId) ?: return
            logger.info("${user.userName}» ${packet.message}")
            Bukkit.getScheduler().runTask(fight.plugin, Runnable { record(user, packet.message) })
        }

        private fun record(user: SteamwarUser, text: String) {
            val player = Bukkit.getPlayer(user.getUUID())
            val team = player?.let { fight.team(it) }
            val message = when {
                team != null -> LocalizedMessage("PARTICIPANT_CHAT", team.coloredName, user.userName, text)
                player != null && fight.isReferee(player) -> LocalizedMessage("FIGHTLEADER_CHAT", user.userName, text)
                else -> LocalizedMessage("SPECTATOR_CHAT", user.userName, text)
            }
            recording.chat(message)
        }
    }
}
