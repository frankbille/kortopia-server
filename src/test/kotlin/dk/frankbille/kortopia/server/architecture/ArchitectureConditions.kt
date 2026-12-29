package dk.frankbille.kortopia.server.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaMethod
import com.tngtech.archunit.core.domain.JavaModifier
import com.tngtech.archunit.core.domain.JavaType
import com.tngtech.archunit.core.domain.properties.HasName
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent
import jakarta.persistence.Entity
import jakarta.servlet.Filter
import jakarta.validation.ConstraintValidator
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository
import org.springframework.stereotype.Controller
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

private const val OWN_CLASSES = "dk.frankbille.kortopia.server"

/** The end of the name for each kind of class. */
private val ROLES =
    mapOf<String, (JavaClass) -> Boolean>(
        "Controller" to { it.isMetaAnnotatedWith(Controller::class.java) },
        "Service" to { it.isMetaAnnotatedWith(Service::class.java) },
        "Repository" to { it.isAssignableTo(Repository::class.java) || it.isMetaAnnotatedWith(REPOSITORY_ANNOTATION) },
        "Configuration" to { it.isAnnotatedWith(Configuration::class.java) },
        "Exception" to { it.isAssignableTo(Throwable::class.java) },
        "Filter" to { it.isAssignableTo(Filter::class.java) },
        "Validator" to { it.isAssignableTo(ConstraintValidator::class.java) },
    )
private val REPOSITORY_ANNOTATION = org.springframework.stereotype.Repository::class.java

val isController: DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("are controllers") { it.isMetaAnnotatedWith(Controller::class.java) }

val isService: DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("are services") { it.isMetaAnnotatedWith(Service::class.java) }

val isRestController: DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("belong to the API") { it.isAnnotatedWith(RestController::class.java) }

fun isNamedOneOf(names: Set<String>): DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("are one of $names") { outermostClassOf(it).simpleName in names }

/** A class or a function inside another, such as a lambda. */
fun isPartOf(outer: DescribedPredicate<JavaClass>): DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("are inside a class that ${outer.description}") { outer.test(outermostClassOf(it)) }

val notUseSql =
    condition<JavaClass>("not use SQL") { javaClass, report ->
        javaClass.directDependenciesFromSelf
            .filter { it.targetClass.packageName.startsWith("org.springframework.jdbc") }
            .forEach { report(it.description) }
        javaClass.methodCallsFromSelf
            .filter { it.target.name == "createNativeQuery" }
            .forEach { report(it.description) }
        javaClass.methods
            .filter { it.hasNativeQuery() }
            .forEach { report("${it.fullName} has a native query") }
    }

val notTakeOrGiveAnEntity =
    condition<JavaMethod>("not take or give an entity") { method, report ->
        (method.parameterTypes + method.returnType)
            .flatMap { it.allInvolvedRawTypes }
            .filter { it.isAnnotatedWith(Entity::class.java) }
            .forEach { report("${method.fullName} has the entity ${it.simpleName}") }
    }

val notHaveAnEntityInAField =
    condition<JavaClass>("not have an entity in a field") { javaClass, report ->
        javaClass.fields.forEach { field ->
            field.type.allInvolvedRawTypes
                .filter { it.isAnnotatedWith(Entity::class.java) }
                .forEach { report("${field.fullName} is the entity ${it.simpleName}") }
        }
    }

val notBeADataClass =
    condition<JavaClass>("not be a data class") { javaClass, report ->
        if (javaClass.methods.any { it.name == "copy" }) {
            report("${javaClass.simpleName} is a data class")
        }
    }

val haveTheNameOfItsRole =
    condition<JavaClass>("have the name of its role") { javaClass, report ->
        val name = javaClass.simpleName
        ROLES
            .filter { (_, hasRole) -> hasRole(javaClass) }
            .filterNot { (ending, _) -> name.endsWith(ending) }
            .forEach { (ending, _) -> report("${javaClass.name} must end in $ending") }
        ROLES
            .filter { (ending, _) -> name.endsWith(ending) }
            .filterNot { (_, hasRole) -> hasRole(javaClass) }
            .forEach { (ending, _) -> report("${javaClass.name} isn't what a name ending in $ending says") }
        if (javaClass.isAnnotatedWith(ConfigurationProperties::class.java) && !name.endsWith("Properties")) {
            report("${javaClass.name} must end in Properties")
        }
    }

val takeAnInputAndGiveAResponse =
    condition<JavaMethod>("take an Input and give a Response") { method, report ->
        method.parameters
            .filter { it.isAnnotatedWith(RequestBody::class.java) }
            .flatMap { it.type.ownClasses() }
            .filterNot { it.simpleName.endsWith("Input") }
            .forEach { report("${method.fullName} takes ${it.simpleName}, which must end in Input") }
        if (JavaModifier.PUBLIC in method.modifiers) {
            method.returnType
                .ownClasses()
                .filterNot { it.simpleName.endsWith("Response") }
                .forEach { report("${method.fullName} gives ${it.simpleName}, which must end in Response") }
        }
    }

val haveAFileOfItsOwn =
    condition<JavaClass>("have a file of its own") { javaClass, report ->
        val file =
            javaClass.source
                .flatMap { it.fileName }
                .orElse("")
        val isException = javaClass.isAssignableTo(Throwable::class.java)
        val mayShareAFile = isException || JavaModifier.PUBLIC !in javaClass.modifiers
        val isFunctionsOfTheFile = javaClass.simpleName == file.replace(".kt", "Kt")
        val hasItsFile = isFunctionsOfTheFile || file == "${javaClass.simpleName}.kt"
        if (javaClass.isTopLevelClass && !mayShareAFile && !hasItsFile) {
            report("${javaClass.simpleName} is in $file")
        }
    }

val notUsePairOrTriple =
    condition<JavaMethod>("not use Pair or Triple") { method, report ->
        val isWritten = JavaModifier.SYNTHETIC !in method.modifiers && "$" !in method.name
        (method.parameterTypes + method.returnType)
            .flatMap { it.allInvolvedRawTypes }
            .filter { isWritten && it.name in setOf("kotlin.Pair", "kotlin.Triple") }
            .distinct()
            .forEach { report("${method.fullName} has a ${it.simpleName}") }
    }

private fun JavaMethod.hasNativeQuery(): Boolean =
    isAnnotatedWith(NativeQuery::class.java) ||
        (isAnnotatedWith(Query::class.java) && getAnnotationOfType(Query::class.java).nativeQuery)

private fun JavaType.ownClasses(): List<JavaClass> =
    allInvolvedRawTypes.filter { it.packageName.startsWith(OWN_CLASSES) }

private fun outermostClassOf(javaClass: JavaClass): JavaClass =
    generateSequence(javaClass) { it.enclosingClass.orElse(null) }.last()

private fun <T : HasName> condition(
    description: String,
    findProblems: (T, (String) -> Unit) -> Unit,
): ArchCondition<T> =
    object : ArchCondition<T>(description) {

        override fun check(
            item: T,
            events: ConditionEvents,
        ) = findProblems(item) { events.add(SimpleConditionEvent.violated(item, it)) }
    }
