package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.db.Database
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.UUID

data class SyncKey(val id: String, val name: String, val createdAt: Long, val lastUsedAt: Long?)

data class NewSyncKey(val id: String, val name: String, val key: String)

/** The program that delivers, by its key. Tied to no user. [since] is when its request came. */
data class Deliverer(val keyId: String, val keyName: String, val since: Long)

/** Keys for the program that delivers. They belong to no user, and are only good for `/ingest`. */
@Component
class SyncKeys(db: Database, private val clock: Clock) {
    private val jdbc = db.jdbc

    fun all(): List<SyncKey> = jdbc.query("SELECT id, name, created_at, last_used_at FROM sync_key ORDER BY created_at, id") { rs, _ ->
        SyncKey(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4).takeIf { !rs.wasNull() })
    }

    fun byId(id: String): SyncKey? = all().firstOrNull { it.id == id }

    fun create(name: String, id: String = UUID.randomUUID().toString()): NewSyncKey {
        val new = NewSyncKey(id, name, Keys.new(Keys.SYNC))
        jdbc.update("INSERT INTO sync_key (id, name, key_hash, created_at) VALUES (?, ?, ?, ?)", new.id, name, Keys.hash(new.key), clock.millis())
        return new
    }

    fun delete(id: String): Boolean = jdbc.update("DELETE FROM sync_key WHERE id = ?", id) > 0

    fun find(key: String): Deliverer? {
        val now = clock.millis()
        val (who, used) = jdbc.query(
            "SELECT id, name, last_used_at FROM sync_key WHERE key_hash = ?", { rs, _ -> Deliverer(rs.getString(1), rs.getString(2), now) to rs.getLong(3) }, Keys.hash(key),
        ).firstOrNull() ?: return null
        if (now - used > 3_600_000) jdbc.update("UPDATE sync_key SET last_used_at = ? WHERE id = ?", now, who.keyId)
        return who
    }

    fun isKnown(key: String): Boolean = find(key) != null
}
