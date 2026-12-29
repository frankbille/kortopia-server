package dk.frankbille.kortopia.server.architecture

import com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameEndingWith
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import dk.frankbille.kortopia.server.web.ApiException
import jakarta.persistence.Entity
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.data.repository.Repository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

private const val SERVER = "dk.frankbille.kortopia.server"

/** The only classes with SQL. A new one needs the owner's yes. */
private val CLASSES_WITH_SQL =
    setOf(
        "CardBatchRepository",
        "CardIndexBatchRepository",
        "CatalogStatisticsRepository",
        "PriceBatchRepository",
        "PriceStatisticsRepository",
    )

/** Not rewritten yet. This list only gets shorter. */
private val UNFINISHED =
    listOf("catalog", "portfolio")
        .map { "$SERVER.$it" }
        .toTypedArray()
private val UNFINISHED_CLASSES = setOf("Database", "LegacyKt", "ApiException", "Housekeeping")

/** By name, as some of them are also the name of a finished class elsewhere. */
private val UNFINISHED_IN_BACKOFFICE =
    setOf(
        "Arrival",
        "CalendarDay",
        "CalendarMonth",
        "DayRow",
        "DayTotals",
        "Delivered",
        "DeliveryPages",
        "Jump",
        "Move",
        "NewestRow",
        "Origin",
        "OverviewPage",
        "Period",
        "PriceChanges",
        "PriceDay",
        "PriceDaysOf",
        "PricePages",
        "PricePoint",
        "PriceSource",
        "PriceTotals",
        "PricedCard",
        "PricelessRow",
        "ProviderButton",
        "Reach",
        "RefusedLine",
        "Rows",
        "ServerStatus",
        "ServerStatusKt",
        "SignInPages",
        "Status",
        "TooFew",
        "Trouble",
    )

/**
 * How the code is built. When one of these fails, the message says what to do instead and which class shows how. Change
 * the code then, and not the rule.
 */
class ArchitectureTest {

    @Nested
    inner class Layers {

        @Test
        fun `a controller only uses services`() {
            noClasses()
                .that(isController)
                .should()
                .dependOnClassesThat(isRepository.or(isDatabaseAccess))
                .describedAs(
                    """
                    A controller takes the request and gives the answer, and knows nothing of the database.
                    Do this: move what needs a repository to a method of the service of the feature, and call that.
                    See SyncKeyController, which only has SyncKeyService.
                    """,
                ).verify()
        }

        @Test
        fun `only services and repositories use a repository`() {
            noClasses()
                .that()
                .areNotMetaAnnotatedWith(Service::class.java)
                .and(isRepository.negate())
                .and(isPartOf(isServiceOrRepository).negate())
                .should()
                .dependOnClassesThat(isRepository)
                .describedAs(
                    """
                    Only a service uses a repository, so that the rules and the transaction are in one place.
                    Do this: give the service of the feature a method for it, and call that from here.
                    See SyncKeyService, which is all that knows SyncKeyRepository.
                    """,
                ).verify()
        }

        @Test
        fun `a transaction begins in a service`() {
            methods()
                .that()
                .areAnnotatedWith(Transactional::class.java)
                .should()
                .beDeclaredInClassesThat()
                .areAnnotatedWith(Service::class.java)
                .describedAs(
                    """
                    A transaction is all that a service does in one method, not a part of it and not more.
                    Do this: put @Transactional on the method of the service, and remove it here.
                    See SyncKeyService.createSyncKey.
                    """,
                ).verify()
        }
    }

    @Nested
    inner class Data {

        @Test
        fun `there is SQL only in a few classes`() {
            classes()
                .that(isNamedOneOf(CLASSES_WITH_SQL).negate())
                .and()
                .doNotHaveSimpleName("DatabaseConfiguration")
                .should(notUseSql)
                .describedAs(
                    """
                    Data is read and written with Spring Data JPA, and not with SQL.
                    Do this, the first that is enough:
                     1. a method whose name is the question, such as SyncKeyRepository.findByKeyHash;
                     2. JPQL in @Query, such as SyncKeyRepository.updateLastUsedAt. It has COUNT, GROUP BY,
                        INSERT ... ON CONFLICT and more;
                     3. for writing thousands of rows at once or statistics over many prices: a method in one of
                        the classes that have SQL already: $CLASSES_WITH_SQL.
                    A new class with SQL needs the owner's yes. Don't add it to the list by yourself.
                    """,
                ).verify()
        }

        @Test
        fun `an entity stays inside`() {
            methods()
                .that()
                .areDeclaredInClassesThat(isController)
                .should(notTakeOrGiveAnEntity)
                .describedAs(
                    """
                    What a controller takes and gives has classes of its own, or a new column would change the API.
                    Do this: make a class such as SyncKeyResponse with a constructor that takes the entity, or
                    CreateSyncKeyInput for what is sent to the server.
                    """,
                ).verify()
        }

        @Test
        fun `what is sent has no entity in it`() {
            classes()
                .that()
                .haveNameMatching(".*(Input|Response|Page|Row)")
                .should(notHaveAnEntityInAField)
                .describedAs(
                    """
                    What is sent out has the fields it needs, and not the entity they come from.
                    Do this: copy them in a constructor that takes the entity. See SyncKeyResponse, and SyncKeyRow for
                    the backoffice.
                    """,
                ).verify()
        }

        @Test
        fun `an entity is an ordinary class`() {
            classes()
                .that()
                .areAnnotatedWith(Entity::class.java)
                .should(notBeADataClass)
                .describedAs(
                    """
                    Two entities are the same when they are the same row, which a data class doesn't know.
                    Do this: write 'class' and not 'data class'. See SyncKey.
                    """,
                ).verify()
        }
    }

    @Nested
    inner class Names {

        @Test
        fun `the end of a name says what the class is`() {
            classes()
                .should(haveTheNameOfItsRole)
                .describedAs(
                    """
                    The end of a class's name says what it is, and is only used for that.
                    Do this: rename the class as it says below. See the package synckey, which has one of nearly each.
                    """,
                ).verify()
        }

        @Test
        fun `what the API takes is an Input, and what it gives a Response`() {
            methods()
                .that()
                .areDeclaredInClassesThat(isRestController)
                .should(takeAnInputAndGiveAResponse)
                .describedAs(
                    """
                    The body that is sent to the API is a class ending in Input, and the answer one ending in Response.
                    Do this: make or rename the class. See CreateSyncKeyInput and SyncKeyResponse.
                    """,
                ).verify()
        }

        @Test
        fun `a file has one class`() {
            classes()
                .should(haveAFileOfItsOwn)
                .describedAs(
                    """
                    A class has a file with its own name, so that it can be found.
                    Do this: move the class to its own file. Only exceptions and private classes may be at the bottom
                    of the file that uses them. See SyncKeyNotFoundException in SyncKeyService.kt.
                    """,
                ).verify()
        }

        @Test
        fun `values that go together have names`() {
            methods()
                .should(notUsePairOrTriple)
                .describedAs(
                    """
                    'first' and 'second' don't say what they are.
                    Do this: make a small data class with names. See CreatedSyncKey, which is what
                    SyncKeyService.createSyncKey gives.
                    """,
                ).verify()
        }
    }

    @Nested
    inner class Packages {

        @Test
        fun `features don't go in circles`() {
            slices()
                .matching("$SERVER.(*)..")
                .should()
                .beFreeOfCycles()
                .describedAs(
                    """
                    A feature may use others, but not one that uses it: the two would be one.
                    Do this: move what both need to the one that is used, or to a package of its own.
                    docs/ARCHITECTURE.md says which feature uses which. AdministrationService shows how: it is used by
                    synckey, and knows nothing of keys.
                    """,
                ).verify()
        }

        @Test
        fun `the pages of the backoffice don't use each other`() {
            slices()
                .matching("$SERVER.backoffice.(*)..")
                .should()
                .notDependOnEachOther()
                .describedAs(
                    """
                    A page of the backoffice doesn't use the classes of another page.
                    Do this: move what both need to the package backoffice, such as Notice.
                    """,
                ).verify()
        }
    }

    private fun ArchRule.verify() = check(finishedClasses)

    private companion object {

        val isRepository =
            assignableTo(Repository::class.java)
                .or(simpleNameEndingWith("Repository"))
                .and(resideInAnyPackage("$SERVER.."))
        val isDatabaseAccess =
            resideInAnyPackage("org.springframework.jdbc..", "java.sql..", "javax.sql..")
                .or(assignableTo(EntityManager::class.java))
        val isServiceOrRepository = isService.or(isRepository)

        val finishedClasses =
            ClassFileImporter()
                .withImportOption(DoNotIncludeTests())
                .importPackages(SERVER)
                .that(
                    resideInAnyPackage(*UNFINISHED)
                        .or(isNamedOneOf(UNFINISHED_CLASSES))
                        .or(resideInAPackage("$SERVER.backoffice").and(isNamedOneOf(UNFINISHED_IN_BACKOFFICE)))
                        .negate(),
                )
    }
}

/** For a rule on several lines, as they are written here. */
private fun ArchRule.describedAs(instruction: String): ArchRule = `as`("\n" + instruction.trimIndent() + "\n")
