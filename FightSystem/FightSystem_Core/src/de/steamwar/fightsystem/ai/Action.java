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

package de.steamwar.fightsystem.ai;

import java.util.List;

public interface Action {
    boolean isCompletable();
    Result step(AI ai);

    enum Result {
        ONGOING,
        FINISHED,
        FAILED,
        ;
    }

    class MoveAction implements Action {

        private final WorldCoordinate destination;
        private List<WorldCoordinate> path;
        private int overDistanceCounter = 0;

        public MoveAction(AI ai, LocalCoordinate destination) {
            this(ai, destination.toWorld(ai.team));
        }

        public MoveAction(AI ai, WorldCoordinate destination) {
            this.destination = destination;
            this.path = ai.navMesh.pathToNearest(ai.getPosition().toWorld(ai.team), destination);
        }

        @Override
        public boolean isCompletable() {
            return !path.isEmpty();
        }

        @Override
        public Result step(AI ai) {
            if (this.path.isEmpty()) return Result.FAILED;
            WorldCoordinate coordinate = path.get(0);

            if (!ai.navMesh.isWalkable(coordinate)) {
                path = ai.navMesh.pathToNearest(ai.getPosition().toWorld(ai.team), destination);
                if (path.isEmpty()) return Result.FAILED;
                coordinate = path.get(0);
            }

            AI.MoveResult moveResult = ai.checkMove(coordinate);
            if (moveResult == AI.MoveResult.OVERDISTANCE) {
                if (overDistanceCounter == 5) {
                    path = ai.navMesh.pathToNearest(ai.getPosition().toWorld(ai.team), destination);
                    return path.isEmpty() ? Result.FAILED : Result.ONGOING;
                }
                if (overDistanceCounter++ > 5) {
                    return Result.FAILED;
                }
                return Result.ONGOING;
            }
            overDistanceCounter = 0;

            if (moveResult == AI.MoveResult.FALLING) {
                return Result.ONGOING;
            }

            if (moveResult == AI.MoveResult.OK) {
                path.remove(0);
                ai.move(coordinate);
            }
            return path.isEmpty() ? Result.FINISHED : Result.ONGOING;
        }
    }

    class InteractAction implements Action {
        private final LocalCoordinate destination;

        public InteractAction(LocalCoordinate destination) {
            this.destination = destination;
        }

        @Override
        public boolean isCompletable() {
            return true;
        }

        @Override
        public Result step(AI ai) {
            ai.interact(destination);
            return Result.FINISHED;
        }
    }
}
