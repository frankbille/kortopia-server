package dk.frankbille.kortopia.server.administration

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface AdministratorActionRepository : JpaRepository<AdministratorAction, Int> {

    fun findAllByOrderByNumberDesc(pageable: Pageable): List<AdministratorAction>

    @Query("SELECT COALESCE(MAX(action.number), 0) FROM AdministratorAction action")
    fun findHighestNumber(): Int
}
