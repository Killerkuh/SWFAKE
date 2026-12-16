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

package de.steamwar.test

import de.steamwar.sql.*
import de.steamwar.sql.internal.KotlinDatabase
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.sqlite.JDBC
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.Connection
import java.util.Properties
import java.util.UUID

/**
 * Simulates the MySQL database with SQLite: a fresh database file with the schema of the Exposed tables. The connections
 * use the SQLite driver Paper ships directly, the driver lookup of Exposed doesn't see the server libraries.
 */
object TestDatabase {

    private val tables = arrayOf(
        AuditLogTable,
        BannedUserIPsTable,
        BauweltMemberTable,
        BugReportTable,
        CheckedSchematicTable,
        EventFightTable,
        EventGroupTable,
        EventRelationTable,
        EventTable,
        ErrorEventTable,
        ErrorGroupTable,
        ErrorInboxTable,
        FightPlayerTable,
        FightTable,
        IgnoreSystemTable,
        LeaderboardTable,
        ModTable,
        NodeDataTable,
        NodeDownloadTable,
        NodeMemberTable,
        PersonalKitTable,
        PunishmentTable,
        RefereeTable,
        SchematicNodeTable,
        ScriptTable,
        SessionTable,
        SteamwarUserTable,
        TeamTable,
        TeamTeilnahmeTable,
        TokenTable,
        UserConfigTable,
        UserPermTable,
    )

    /** Connects SpigotCore to a new SQLite database, once per server start */
    fun install(file: File = File("steamwar-test.db")) {
        if (KotlinDatabase.db != null) return

        file.delete()
        val url = "jdbc:sqlite:${file.absolutePath}"
        val db = Database.connect({ mysqlCompatible(JDBC().connect(url, Properties())) })
        mysqlDefaults()
        transaction(db) {
            SchemaUtils.create(*tables)
            // The MySQL schema still has this column, the Exposed table no longer declares it
            exec("ALTER TABLE SchematicNode ADD COLUMN NodeRank INTEGER NOT NULL DEFAULT 0")
            // Users are created in the public team
            TeamTable.insert {
                it[id] = 0
                it[kuerzel] = "PUB"
                it[color] = "e"
                it[name] = "Public"
                it[deleted] = true
            }
            // The first fake player of Assayer, user 1 owns the Bauwelt of the BauSystem tests (the world is named 1)
            SteamwarUserTable.insert {
                it[id] = 1
                it[uuid] = UUID.nameUUIDFromBytes("OfflinePlayer:Tester1".toByteArray()).toString()
                it[username] = "Tester1"
            }
        }
        KotlinDatabase.db = db
    }

    /** MySQL syntax in the raw SQL of CommonCore and its SQLite replacement */
    private val mysqlSyntax = listOf("<=>" to " IS ", "NOW()" to "CURRENT_TIMESTAMP")

    /** Rewrites the MySQL syntax of the statements the connection prepares */
    private fun mysqlCompatible(connection: Connection): Connection =
        Proxy.newProxyInstance(TestDatabase::class.java.classLoader, arrayOf(Connection::class.java)) { _, method, args ->
            val sql = args?.firstOrNull()
            if (sql is String && method.name in setOf("prepareStatement", "prepareCall", "nativeSQL")) {
                args[0] = mysqlSyntax.fold(sql) { rewritten, (mysql, sqlite) -> rewritten.replace(mysql, sqlite) }
            }
            try {
                method.invoke(connection, *(args ?: emptyArray()))
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        } as Connection

    /** Defaults of the MySQL schema the Exposed tables don't declare, the code relies on them when inserting */
    private fun mysqlDefaults() {
        SteamwarUserTable.team.defaultValueFun = { EntityID(0, TeamTable) }
        SteamwarUserTable.leader.defaultValueFun = { false }
        SteamwarUserTable.manualLocale.defaultValueFun = { false }
        SteamwarUserTable.bedrock.defaultValueFun = { false }
        SchematicNodeTable.config.defaultValueFun = { 0 }
    }
}
