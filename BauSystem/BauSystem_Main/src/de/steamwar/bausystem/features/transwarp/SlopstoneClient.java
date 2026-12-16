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

package de.steamwar.bausystem.features.transwarp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.util.Optional;
import java.util.UUID;

/**
 * Blocking client of the SlopStone service, one request per connection (TRANSWARP.md, "Service protocol").
 * Never call it on the main thread. Requests for a job the service does not know return an empty Optional or false.
 */
final class SlopstoneClient {

    private static final UnixDomainSocketAddress ADDRESS = UnixDomainSocketAddress.of(System.getProperty("transwarp.socket", "/run/slopstone/slopstone.sock"));

    private static final int OP_SUBMIT = 1;
    private static final int OP_STATUS = 2;
    private static final int OP_FETCH = 3;
    private static final int OP_CANCEL = 4;

    private static final int CODE_OK = 0;
    private static final int CODE_ERROR = 1;
    private static final int CODE_UNKNOWN_JOB = 2;

    static final int STATE_QUEUED = 0;
    static final int STATE_DONE = 2;
    static final int STATE_FAILED = 3;

    private SlopstoneClient() {
    }

    /** queuePosition (1-based) is only set for {@link #STATE_QUEUED}, error only for {@link #STATE_FAILED} */
    record Status(int state, long ticksDone, long ticksTotal, int queuePosition, String error) {
    }

    record Result(long ticksRun, Snapshot snapshot) {
    }

    /** A request the service answered with an error */
    static final class ServiceException extends IOException {

        ServiceException(String message) {
            super(message);
        }
    }

    static UUID submit(long ticks, Snapshot snapshot) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(body);
        out.writeByte(OP_SUBMIT);
        out.writeLong(ticks);
        snapshot.write(out);
        out.flush();
        DataInputStream response = request(body.toByteArray());
        if (response == null) throw new ServiceException("Unknown job on submit");
        return Snapshot.readUuid(response);
    }

    static Optional<Status> status(UUID job) throws IOException {
        DataInputStream response = request(jobRequest(OP_STATUS, job));
        if (response == null) return Optional.empty();
        int state = response.readUnsignedByte();
        long done = response.readLong();
        long total = response.readLong();
        int queuePosition = state == STATE_QUEUED ? response.readInt() : 0;
        String error = state == STATE_FAILED ? Snapshot.readString(response) : null;
        return Optional.of(new Status(state, done, total, queuePosition, error));
    }

    static Optional<Result> fetch(UUID job) throws IOException {
        DataInputStream response = request(jobRequest(OP_FETCH, job));
        if (response == null) return Optional.empty();
        long ticksRun = response.readLong();
        return Optional.of(new Result(ticksRun, Snapshot.read(response)));
    }

    /** Stops the job and removes it with its result, false if the service does not know it */
    static boolean cancel(UUID job) throws IOException {
        return request(jobRequest(OP_CANCEL, job)) != null;
    }

    private static byte[] jobRequest(int op, UUID job) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream(17);
        DataOutputStream out = new DataOutputStream(body);
        out.writeByte(op);
        Snapshot.writeUuid(out, job);
        out.flush();
        return body.toByteArray();
    }

    /** Sends one frame and reads the answer: the OK response, null for an unknown job */
    private static DataInputStream request(byte[] body) throws IOException {
        byte[] responseBody;
        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(ADDRESS);
            DataOutputStream out = new DataOutputStream(Channels.newOutputStream(channel));
            out.writeInt(body.length);
            out.write(body);
            out.flush();

            DataInputStream in = new DataInputStream(Channels.newInputStream(channel));
            int length = in.readInt();
            if (length < 1) throw new IOException("Invalid response length " + length);
            responseBody = in.readNBytes(length);
            if (responseBody.length != length) throw new IOException("Response ended early");
        }

        DataInputStream response = new DataInputStream(new ByteArrayInputStream(responseBody));
        int code = response.readUnsignedByte();
        return switch (code) {
            case CODE_OK -> response;
            case CODE_ERROR -> throw new ServiceException(Snapshot.readString(response));
            case CODE_UNKNOWN_JOB -> null;
            default -> throw new IOException("Unknown response code " + code);
        };
    }
}
