package com.thousandlabs.willofd.telechargement

import com.thousandlabs.willofd.util.Formats
import kotlinx.coroutines.delay

/**
 * Régulateur de connexions partagé par tous les téléchargements.
 *
 * Sur une bonne connexion, il monte jusqu'à 16 connexions simultanées. Sur un réseau faible (Wi-Fi qui capte mal,
 * réseau saturé), il redescend : quelques connexions qui avancent valent mieux que seize qui se partagent un filet
 * de débit, expirent les unes après les autres et recommencent sans fin.
 *
 * Principe : départ prudent (4 connexions), une connexion de plus tant que le débit total progresse, retour en
 * arrière si la connexion ajoutée n'apporte rien, division par deux dès que des connexions expirent ou sont coupées.
 */
object Regulateur {
    const val MAX = 16
    private const val MIN = 1
    private const val DEPART = 4
    /** Durée d'une mesure du débit. */
    private const val FENETRE = 3_000L
    /** Au-delà de cette pause sans activité, on repart de zéro (le réseau a pu changer). */
    private const val OUBLI = 20_000L
    /** En dessous de ce débit, le réseau est signalé comme lent. */
    private const val LENT = 150L * 1024

    private val verrou = Any()
    @Volatile var limite = DEPART
        private set
    private var actifs = 0
    private var debutFenetre = System.currentTimeMillis()
    private var octetsFenetre = 0L
    private var erreursFenetre = 0
    private var debitPrecedent = 0.0
    private var aMonte = false
    private var palier = 0
    /** Débit total lissé, en octets par seconde. */
    @Volatile var debit = 0.0
        private set

    /** Exécute une connexion quand une place se libère. */
    suspend fun <T> avec(action: suspend () -> T): T {
        while (true) {
            val pris = synchronized(verrou) {
                evaluer()
                if (actifs < limite) { actifs++; true } else false
            }
            if (pris) break
            delay(150)
        }
        try {
            return action()
        } finally {
            synchronized(verrou) { actifs = (actifs - 1).coerceAtLeast(0) }
        }
    }

    /** Octets reçus (toutes connexions confondues). */
    fun recu(n: Int) {
        if (n <= 0) return
        synchronized(verrou) {
            octetsFenetre += n
            evaluer()
        }
    }

    /** Connexion expirée ou coupée : signe que le réseau sature. */
    fun echec() {
        synchronized(verrou) {
            erreursFenetre++
            evaluer()
        }
    }

    private fun evaluer() {
        val maintenant = System.currentTimeMillis()
        val ecoule = maintenant - debutFenetre
        if (ecoule < FENETRE) return
        if (ecoule > OUBLI && actifs == 0) {
            limite = DEPART; debit = 0.0; debitPrecedent = 0.0; aMonte = false; palier = 0
        } else {
            val d = octetsFenetre * 1000.0 / ecoule
            debit = if (debit == 0.0) d else debit * 0.5 + d * 0.5
            when {
                erreursFenetre > 0 -> { limite = maxOf(MIN, limite / 2); palier = 3; aMonte = false }
                // La connexion ajoutée n'a rien apporté : retour au palier précédent, puis on patiente.
                aMonte && d < debitPrecedent * 1.05 -> { limite = maxOf(MIN, limite - 1); palier = 5; aMonte = false }
                palier > 0 -> { palier--; aMonte = false }
                actifs >= limite && limite < MAX -> { limite++; aMonte = true }
                else -> aMonte = false
            }
            debitPrecedent = d
        }
        debutFenetre = maintenant
        octetsFenetre = 0L
        erreursFenetre = 0
    }

    /** Texte ajouté à l'avancement : débit actuel et, s'il y a lieu, signalement d'un réseau lent. */
    fun etat(): String {
        val d = debit.toLong()
        if (d <= 0L) return ""
        val vitesse = "${Formats.taille(d)}/s"
        return if (d < LENT) " · réseau lent ($vitesse)" else " · $vitesse"
    }
}
