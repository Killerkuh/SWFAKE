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

package de.steamwar.routes

import de.steamwar.ResponseError
import de.steamwar.plugins.SWUserSession
import de.steamwar.sql.SteamwarUser
import io.ktor.client.*
import io.ktor.client.engine.java.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sessions.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class UsernamePassword(val name: String, val password: String, val keepLoggedIn: Boolean = false)

// Discord application of the website login (public, also in the website's OAuth link)
private const val DISCORD_CLIENT_ID = "869606970099904562"

fun Route.configureAuth() {
    route("/auth") {
        val client = HttpClient(Java) {
            install(ContentNegotiation) {
                json()
            }
        }

        post {
            val request = call.receive<UsernamePassword>()

            SteamwarUser.clear()
            val user = SteamwarUser.get(request.name)
            val valid = user?.verifyPassword(request.password)
                ?: false

            if (!valid) {
                call.respond(HttpStatusCode.Forbidden, ResponseError("Invalid username or password", "invalid"))
                return@post
            }

            call.sessions.set(SWUserSession(user.getId()))
            call.respond(ResponseUser(user))
        }

        delete {
            call.sessions.clear<SWUserSession>()
            call.respond(HttpStatusCode.NoContent)
        }

        route("/discord") {
            post {
                val token = call.receiveText()

                val res = client.get("https://discord.com/api/v10/oauth2/@me") {
                    headers {
                        append("Authorization", "Bearer $token")
                    }
                }
                if (!res.status.isSuccess()) {
                    call.respond(HttpStatusCode.Forbidden, ResponseError("Invalid Discord token", "invalid"))
                    return@post
                }

                val resJson = Json.parseToJsonElement(res.bodyAsText()).jsonObject
                val discordId = resJson["user"]?.jsonObject?.get("id")?.jsonPrimitive?.content
                // Only accept tokens issued to our own application. Otherwise any Discord app the user ever authorized
                // (or any site that logs in with Discord) could replay its token here and log in as them.
                val applicationId = resJson["application"]?.jsonObject?.get("id")?.jsonPrimitive?.content

                if (discordId == null || applicationId != DISCORD_CLIENT_ID) {
                    call.respond(HttpStatusCode.Forbidden, ResponseError("Invalid Discord token", "invalid"))
                    return@post
                }

                SteamwarUser.clear()
                val user = SteamwarUser.get(discordId.toLong())

                if (user == null) {
                    call.respond(HttpStatusCode.Forbidden, ResponseError("Discord account not linked", "not_linked"))
                    return@post
                }

                call.sessions.set(SWUserSession(user.getId()))
                call.respond(ResponseUser(user))
            }
        }
    }
}