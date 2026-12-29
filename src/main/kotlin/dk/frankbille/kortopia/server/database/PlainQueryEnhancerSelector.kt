package dk.frankbille.kortopia.server.database

import org.springframework.data.jpa.repository.query.DeclaredQuery
import org.springframework.data.jpa.repository.query.QueryEnhancerFactories
import org.springframework.data.jpa.repository.query.QueryEnhancerFactory
import org.springframework.data.jpa.repository.query.QueryEnhancerSelector

/**
 * Spring Data parses each query itself, to be able to add sorting and counting to it. Here a query is complete as it is
 * written, and Hibernate parses and checks it at the start anyway. Without a second parser the server starts sooner,
 * and needs less memory.
 */
class PlainQueryEnhancerSelector : QueryEnhancerSelector {

    override fun select(query: DeclaredQuery): QueryEnhancerFactory = QueryEnhancerFactories.fallback()
}
