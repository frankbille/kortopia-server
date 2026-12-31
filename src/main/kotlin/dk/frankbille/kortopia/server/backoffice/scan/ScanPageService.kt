package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.CardRowService
import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.backoffice.QueryParameter
import dk.frankbille.kortopia.server.backoffice.findText
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper

private const val PAIRS_ON_A_PAGE = 25
private const val VERSIONS_SHOWN = 6

/** In the address, where the rule is. No rule can have a dash. */
private const val WHERE_IT_ASKED = "it-asked"

/** The rule that the limits are for. */
private const val BY_PICTURE = "artwork"

/** What the scanner's rules are called here. One that isn't known is shown as the scanner names it. */
private val RULE_TITLES =
    mapOf(
        "number" to "Number and picture",
        BY_PICTURE to "Picture",
        "numberOnly" to "Only the number",
    )

/**
 * What the scans say about the scanner. **Only totals, and never who scanned what**: nothing here knows of a user. All is
 * counted when a page is opened.
 */
@Service
class ScanPageService(
    private val scanCountRepository: ScanCountRepository,
    private val replayCountRepository: ReplayCountRepository,
    private val cardRowService: CardRowService,
    private val properties: KortopiaProperties,
    private val json: ObjectMapper,
) {

    fun describeOverview(
        app: String?,
        by: String?,
        buildPaging: (total: Long) -> Paging,
    ): ScanOverviewPage {
        val apps = findApps(app)
        val split = ScanSplit.of(by)
        val groups = countBy(split, apps)
        val paging = buildPaging(groups.size.toLong())
        val shownGroups = groups.drop(paging.offset.toInt()).take(paging.size)
        return ScanOverviewPage(
            isReceiving = properties.scanResults,
            keptDays = properties.scanDays,
            apps = apps.buildChoices { buildAddress("", it, QueryParameter("by", split.key)) },
            all = scanCountRepository.countAll(apps.isAny, apps.chosen),
            asked = scanCountRepository.countAsked(apps.isAny, apps.chosen),
            splits = ScanSplit.buildChoices(split) { buildAddress("", apps.key, QueryParameter("by", it.key)) },
            split = split,
            rows = buildRows(split, shownGroups),
            paging = paging,
        )
    }

    /** @param buildPaging for a list of so many, so many at a time */
    fun describeMixedUp(
        app: String?,
        pictures: String?,
        buildPaging: (total: Long, size: Int) -> Paging,
    ): MixedUpPage {
        val apps = findApps(app)
        val kind = MixedUpKind.of(pictures)
        val isAnyPicture = kind.isSamePicture == null
        val isSamePicture = kind.isSamePicture ?: false
        val total = scanCountRepository.countMixedPairs(apps.isAny, apps.chosen, isAnyPicture, isSamePicture)
        val paging = buildPaging(total, PAIRS_ON_A_PAGE)
        val pairs =
            scanCountRepository.findMixedPairs(
                isAnyApp = apps.isAny,
                app = apps.chosen,
                isAnyPicture = isAnyPicture,
                isSamePicture = isSamePicture,
                pageable = paging.toPageable(),
            )
        val cards =
            cardRowService
                .findRows(pairs.flatMap { listOf(it.firstId, it.secondId) }.distinct())
                .associateBy { it.id }
        return MixedUpPage(
            all = scanCountRepository.countAll(apps.isAny, apps.chosen),
            apps = apps.buildChoices { buildAddress("/mixed-up", it, QueryParameter("pictures", kind.key)) },
            kinds =
                MixedUpKind.buildChoices(
                    kind,
                ) { buildAddress("/mixed-up", apps.key, QueryParameter("pictures", it.key)) },
            rows = pairs.map { MixedPairRow(listOfNotNull(cards[it.firstId], cards[it.secondId]), it) },
            paging = paging,
        )
    }

    fun describeLimits(
        app: String?,
        rule: String?,
        measureKey: String?,
    ): ScanLimitsPage {
        val apps = findApps(app)
        val measure = LimitMeasure.of(measureKey)
        val groups = scanCountRepository.countByRule(apps.isAny, apps.chosen)
        val all = scanCountRepository.countAll(apps.isAny, apps.chosen)
        val rules = groups.mapNotNull { it.key } + if (all.asked > 0) listOf(WHERE_IT_ASKED) else emptyList()
        val chosenRule =
            rule?.takeIf { it in rules } ?: BY_PICTURE.takeIf { it in rules } ?: rules.firstOrNull().orEmpty()
        val isAsked = chosenRule == WHERE_IT_ASKED

        fun address(
            newApp: String?,
            newRule: String,
            newMeasure: LimitMeasure,
        ) = buildAddress("/limits", newApp, QueryParameter("rule", newRule), QueryParameter("measure", newMeasure.key))

        val group = groups.firstOrNull { it.key == chosenRule } ?: all

        return ScanLimitsPage(
            apps = apps.buildChoices { address(it, chosenRule, measure) },
            rules = rules.map { Choice(describeRule(it), address(apps.key, it, measure), it == chosenRule) },
            measures = LimitMeasure.buildChoices(measure) { address(apps.key, chosenRule, it) },
            measure = measure,
            isAboutAsked = isAsked,
            group = group,
            cards = if (isAsked) scanCountRepository.countAsked(apps.isAny, apps.chosen).cards else group.knownCards,
            table =
                LimitTable(
                    measure = measure,
                    counts = countValues(measure, apps, isAsked, chosenRule),
                    isLooser = isAsked,
                    isWithLimit = isAsked || chosenRule == BY_PICTURE,
                ),
        )
    }

    fun describeVersions(
        newerKey: String?,
        olderKey: String?,
    ): ScanVersionsPage {
        val versions = replayCountRepository.findNewestVersions(Limit.of(VERSIONS_SHOWN))
        val newer = versions.firstOrNull { it.key == newerKey } ?: versions.firstOrNull()
        val others = versions.filter { it != newer }
        val older = others.firstOrNull { it.key == olderKey } ?: others.firstOrNull()
        if (newer == null || older == null) {
            return ScanVersionsPage(emptyList(), emptyList(), null)
        }

        fun address(
            newNewer: ScannerVersion,
            newOlder: ScannerVersion,
        ) = PageAddresses.page(
            "${PageAddresses.SCANS}/versions",
            QueryParameter("newer", newNewer.key),
            QueryParameter("older", newOlder.key),
        )

        return ScanVersionsPage(
            // Choosing the one it is compared with turns the two around.
            newer = versions.map { Choice(it.title, address(it, if (it == older) newer else older), it == newer) },
            older = others.map { Choice(it.title, address(newer, it), it == older) },
            comparison =
                ScanComparison(
                    older = older,
                    newer = newer,
                    cards = replayCountRepository.countCards(older.app, older.data, newer.app, newer.data),
                    pairs = replayCountRepository.compare(older.app, older.data, newer.app, newer.data),
                ),
        )
    }

    private fun countBy(
        split: ScanSplit,
        apps: ChosenApp,
    ): List<ScanGroup> =
        when (split) {
            ScanSplit.RULE -> scanCountRepository.countByRule(apps.isAny, apps.chosen)
            ScanSplit.LANGUAGE -> scanCountRepository.countByLanguage(apps.isAny, apps.chosen)
            ScanSplit.SET -> scanCountRepository.countBySet(apps.isAny, apps.chosen)
            ScanSplit.DEVICE -> scanCountRepository.countByDevice(apps.isAny, apps.chosen)
        }

    private fun buildRows(
        split: ScanSplit,
        groups: List<ScanGroup>,
    ): List<ScanRow> {
        val setNames = if (split == ScanSplit.SET) findSetNames(groups.mapNotNull { it.key }) else emptyMap()
        return groups.map { group ->
            val key = group.key
            when {
                key == null -> ScanRow("No card to go by", null, null, group)
                split == ScanSplit.RULE -> ScanRow(describeRule(key), null, null, group)
                split == ScanSplit.LANGUAGE -> ScanRow(Format.language(key), null, PageAddresses.language(key), group)
                split == ScanSplit.SET -> ScanRow(setNames[key] ?: key, key, PageAddresses.set(key), group)
                else -> ScanRow(key, null, null, group)
            }
        }
    }

    private fun findSetNames(ids: List<String>): Map<String, String?> =
        if (ids.isEmpty()) {
            emptyMap()
        } else {
            scanCountRepository
                .findSets(ids)
                .associate { it.id to json.readTree(it.body).findText("name") }
        }

    private fun countValues(
        measure: LimitMeasure,
        apps: ChosenApp,
        isAsked: Boolean,
        rule: String,
    ): List<MeasuredCount> =
        when (measure) {
            LimitMeasure.SIMILARITY -> scanCountRepository.countSimilarities(apps.isAny, apps.chosen, isAsked, rule)
            LimitMeasure.MARGIN -> scanCountRepository.countMargins(apps.isAny, apps.chosen, isAsked, rule)
            LimitMeasure.FRAMES -> scanCountRepository.countFrames(apps.isAny, apps.chosen, isAsked, rule)
        }

    private fun describeRule(rule: String): String =
        if (rule == WHERE_IT_ASKED) "Where it asked" else RULE_TITLES[rule] ?: rule

    private fun buildAddress(
        path: String,
        app: String?,
        vararg more: QueryParameter,
    ): String = PageAddresses.page(PageAddresses.SCANS + path, QueryParameter("app", app), *more)

    private fun findApps(app: String?): ChosenApp =
        ChosenApp(scanCountRepository.findNewestApps(Limit.of(VERSIONS_SHOWN)), app)

    /** The version of the app that a page is about, or all of them. */
    private class ChosenApp(
        private val apps: List<String>,
        asked: String?,
    ) {

        /** In the address. Null for all. */
        val key = asked?.takeIf { it in apps }
        val isAny = key == null
        val chosen = key.orEmpty()

        /** Null where there is nothing to choose. */
        fun buildChoices(buildAddress: (String?) -> String): List<Choice>? =
            if (apps.size < 2) {
                null
            } else {
                listOf(Choice("All versions", buildAddress(null), isAny)) +
                    apps.map { Choice(it, buildAddress(it), it == key) }
            }
    }
}
