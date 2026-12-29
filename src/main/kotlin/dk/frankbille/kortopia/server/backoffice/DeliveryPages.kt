package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.delivery.DeliveryRecordService
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.web.notFound
import jakarta.servlet.http.HttpServletRequest
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import java.sql.ResultSet

/** A row of `delivery`. */
data class Delivered(
    val id: String, private val kind: String, val about: String?, val key: String, val beganAt: Long, val endedAt: Long, val requests: Long, private val outcome: String,
    private val note: String?, val added: Long, val changed: Long, val unchanged: Long, val removed: Long, val refused: Long,
) {
    val what = when (kind) { "sets" -> "Sets"; "cards" -> "Cards"; "prices" -> "Prices"; else -> "Pictures" }
    val isPictures get() = kind == "images"
    val saved get() = outcome == "saved"
    val took get() = Format.took(endedAt - beganAt)

    /** Why nothing was saved. */
    val why: String get() = note ?: when (outcome) {
        "strict" -> "Something was refused, and the program asked for all or nothing"
        "too_many_refused" -> "More than 10% was refused"
        "too_many_removals" -> "It would have removed more than the program said"
        "too_large" -> "It was too large"
        "interrupted" -> "The connection was lost before all had come"
        else -> "Something went wrong on the server. Its log says more"
    }
}

data class RefusedLine(val line: Long, val item: String?, val code: String, val detail: String)

/** What has been delivered, as [DeliveryRecordService] remembers it. */
@Controller
@RequestMapping("$BACKOFFICE/deliveries")
class DeliveryPages(private val db: Database) {
    private val jdbc = db.jdbc

    @GetMapping
    fun list(@RequestParam show: String?, request: HttpServletRequest, model: Model): String {
        val trouble = show == "trouble"
        fun count(where: String) = jdbc.queryForObject<Long>("SELECT COUNT(*) FROM delivery $where")!!
        val (all, wrong) = count("") to count(TROUBLE)
        val paging = Paging.of(request, if (trouble) wrong else all)
        model.addAttribute("choices", listOf(Choice("All", PageAddresses.DELIVERIES, !trouble, all), Choice("With something refused or not saved", PageAddresses.page(PageAddresses.DELIVERIES, QueryParameter("show", "trouble")), trouble, wrong)))
        model.addAttribute("deliveries", jdbc.query("SELECT * FROM delivery ${if (trouble) TROUBLE else ""} ORDER BY began_at DESC, id DESC LIMIT ? OFFSET ?", ::row, paging.size, paging.offset))
        model.addAttribute("paging", paging)
        return "backoffice/deliveries"
    }

    @GetMapping("/{id}")
    fun one(@PathVariable id: String, model: Model): String {
        model.addAttribute("delivery", jdbc.query("SELECT * FROM delivery WHERE id = ?", ::row, id).firstOrNull() ?: throw notFound("There is no such delivery. Those older than a year are deleted"))
        model.addAttribute("lines", jdbc.query("SELECT line, item, code, detail FROM delivery_refused WHERE delivery_id = ? ORDER BY number", { rs, _ ->
            RefusedLine(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4))
        }, id))
        return "backoffice/delivery"
    }

    private fun row(rs: ResultSet, @Suppress("UNUSED_PARAMETER") number: Int) = Delivered(
        rs.getString("id"), rs.getString("kind"), rs.getString("about"), rs.getString("key_name"), rs.getLong("began_at"), rs.getLong("ended_at"), rs.getLong("requests"),
        rs.getString("outcome"), rs.getString("note"), rs.getLong("added"), rs.getLong("changed"), rs.getLong("unchanged"), rs.getLong("removed"), rs.getLong("refused"),
    )

    private companion object {
        const val TROUBLE = "WHERE (refused > 0 OR outcome <> 'saved')"
    }
}
