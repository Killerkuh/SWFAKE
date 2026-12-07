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

package de.steamwar.fightsystem.record;

import de.steamwar.fightsystem.Config;
import de.steamwar.result.Result;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.zip.GZIPInputStream;

public class FileSource extends PacketSource {

    public static File replayFile(int fightId) {
        return new File("/mnt/storage/replays", fightId + ".replay");
    }

    /** Starts the replay server or the replay of this arena, if it has one. */
    public static Result<Void, IOException> startReplay() {
        if (Config.replayserver()) {
            return LiveServer.start().asVoid();
        }

        if (Config.ReplayID > 0) {
            return open(replayFile(Config.ReplayID)).asVoid();
        }
        return Result.ok();
    }

    private FileSource(InputStream inputStream) {
        super(inputStream);
        new PacketProcessor(this);
    }

    public static Result<FileSource, IOException> open(File fightFile) {
        return Result.catching(IOException.class, () -> new GZIPInputStream(Files.newInputStream(fightFile.toPath()))).map(FileSource::new);
    }

    @Override
    boolean isClosed() {
        return Result.catching(IOException.class, () -> available() == 0)
                .orElse(true);
    }

    @Override
    boolean async() {
        return false;
    }
}
