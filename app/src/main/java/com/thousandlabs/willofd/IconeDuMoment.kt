package com.thousandlabs.willofd

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.thousandlabs.willofd.donnees.Reglages
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Les quatre icônes de Will of D et leur emploi du temps : pour chaque plage horaire,
 * vous choisissez l'icône affichée (et donc l'ordre dans lequel elles se succèdent).
 */
object IconeDuMoment {

    enum class Icone(val alias: String, val nom: String, val dessin: Int) {
        D_GRAVE("IconeA", "D gravé", R.drawable.ic_launcher_foreground),
        BOUSSOLE("IconeB", "Boussole-bouclier", R.drawable.ic_fg_b),
        STELE("IconeC", "Stèle à la flamme", R.drawable.ic_fg_c),
        LANTERNE("IconeD", "Lanterne de navire", R.drawable.ic_fg_d)
    }

    /** Une plage commence à [debut] heures et dure jusqu'au début de la plage suivante. */
    data class Plage(val debut: Int, val icone: Icone)

    private val PAR_DEFAUT = listOf(
        Plage(6, Icone.D_GRAVE),
        Plage(12, Icone.BOUSSOLE),
        Plage(18, Icone.STELE),
        Plage(21, Icone.LANTERNE)
    )

    /** -1 : selon l'heure ; sinon, numéro de l'icône gardée en permanence. */
    var fixe: Int
        get() = Reglages.entier("icone_fixe", -1)
        set(v) = Reglages.ecrire("icone_fixe", v)

    var plages: List<Plage>
        get() = runCatching {
            val a = JSONArray(Reglages.texte("icone_plages", ""))
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                Plage(o.getInt("debut").coerceIn(0, 23), Icone.entries[o.getInt("icone").coerceIn(0, 3)])
            }.distinctBy { it.debut }.sortedBy { it.debut }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: PAR_DEFAUT
        set(v) {
            val a = JSONArray()
            v.distinctBy { it.debut }.sortedBy { it.debut }.forEach { a.put(JSONObject().put("debut", it.debut).put("icone", it.icone.ordinal)) }
            Reglages.ecrire("icone_plages", a.toString())
        }

    fun reinitialiser() = Reglages.retirer("icone_plages")

    /** Heure de fin d'une plage (début de la suivante, en tournant sur 24 h). */
    fun fin(l: List<Plage>, i: Int): Int = l[(i + 1) % l.size].debut

    fun pourHeure(heure: Int): Icone {
        val l = plages
        return (l.lastOrNull { it.debut <= heure } ?: l.last()).icone
    }

    fun voulue(): Icone = Icone.entries.getOrNull(fixe) ?: pourHeure(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))

    fun actuelle(context: Context): Icone? {
        val pm = context.packageManager
        return Icone.entries.firstOrNull { ic ->
            val etat = pm.getComponentEnabledSetting(ComponentName(context, "${context.packageName}.${ic.alias}"))
            etat == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (etat == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && ic == Icone.D_GRAVE)
        }
    }

    fun aChanger(context: Context): Boolean = runCatching { actuelle(context) != voulue() }.getOrDefault(false)

    /** Active la bonne icône d'abord, puis éteint les autres : il en reste toujours une. */
    fun appliquer(context: Context) {
        val cible = voulue()
        if (actuelle(context) == cible) return
        // Un changement d'icône peut arrêter l'application sur certains téléphones : jamais pendant un téléchargement.
        if (com.thousandlabs.willofd.telechargement.Telechargeur.actives > 0) {
            runCatching { programmerBientot(context) }
            return
        }
        val pm = context.packageManager
        runCatching {
            pm.setComponentEnabledSetting(
                ComponentName(context, "${context.packageName}.${cible.alias}"),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP
            )
            Icone.entries.filter { it != cible }.forEach {
                pm.setComponentEnabledSetting(
                    ComponentName(context, "${context.packageName}.${it.alias}"),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    private fun minutesAvantProchainePlage(): Long {
        val c = Calendar.getInstance()
        val h = c.get(Calendar.HOUR_OF_DAY)
        val m = c.get(Calendar.MINUTE)
        val debuts = plages.map { it.debut }
        val suivant = debuts.firstOrNull { it > h } ?: (debuts.first() + 24)
        return ((suivant - h) * 60L - m).coerceAtLeast(1)
    }

    /** Heure exacte (en millisecondes) du prochain changement de plage. */
    private fun prochainePlageA(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.SECOND, 5); c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.MINUTE, minutesAvantProchainePlage().toInt())
        return c.timeInMillis
    }

    /**
     * Peut-on changer l'icône maintenant sans gêner ? Oui si Will of D est fermée ; si elle est
     * en arrière-plan, seulement écran éteint ou après 10 minutes sans y revenir. Jamais quand
     * elle est à l'écran, pendant un téléchargement (vérifié dans [appliquer]) ni avec des onglets
     * privés ouverts. Les autres onglets sont restaurés à la réouverture.
     */
    fun momentPropice(context: Context): Boolean {
        if (!MainActivity.vivante) return true
        if (MainActivity.auPremierPlan) return false
        // Les onglets privés ne sont jamais gardés : on ne ferme pas l'application tant qu'il y en a.
        if (runCatching { com.thousandlabs.willofd.navigateur.Navigateur.onglets.any { it.prive } }.getOrDefault(true)) return false
        val ecranEteint = runCatching { !(context.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive }.getOrDefault(false)
        val depuis = MainActivity.arrierePlanDepuis
        return ecranEteint || (depuis > 0 && System.currentTimeMillis() - depuis >= 10 * 60_000L)
    }

    /** Change l'icône si elle n'est plus la bonne et si le moment s'y prête. */
    fun essayer(context: Context) {
        if (aChanger(context) && momentPropice(context)) appliquer(context)
    }

    /**
     * Trois filets de sécurité pour que l'icône change toute seule :
     * 1. un réveil Android à l'heure pile de chaque plage (il passe même en mode économie) ;
     * 2. une vérification toutes les 15 minutes en secours ;
     * 3. un contrôle à chaque extinction de l'écran, si Will of D est restée en arrière-plan.
     * Le réveil est reprogrammé après un redémarrage, une mise à jour ou un changement d'heure.
     */
    fun programmer(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            "icone_du_moment", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<TravailIcone>(15, TimeUnit.MINUTES).build()
        )
        wm.cancelUniqueWork("icone_plage") // remplacé par le réveil Android, plus ponctuel
        programmerProchainePlage(context)
        ecouterExtinction(context)
    }

    fun programmerProchainePlage(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context, 7401, Intent(context, RecepteurIcone::class.java).setAction(RecepteurIcone.ACTION_PLAGE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val a = prochainePlageA()
        runCatching {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, a, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, a, pi)
        }.onFailure { runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, a, pi) } }
    }

    private var recepteurEcran: BroadcastReceiver? = null

    private fun ecouterExtinction(context: Context) {
        if (recepteurEcran != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { runCatching { essayer(c.applicationContext) } }
        }
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                context.applicationContext, r, IntentFilter(Intent.ACTION_SCREEN_OFF),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
            )
            recepteurEcran = r
        }
    }

    /** Après la sortie de l'application : essai une minute plus tard, puis après 10 minutes d'absence. */
    fun programmerBientot(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniqueWork("icone_bientot", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TravailIcone>().setInitialDelay(1, TimeUnit.MINUTES).build())
        wm.enqueueUniqueWork("icone_apres_pause", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TravailIcone>().setInitialDelay(11, TimeUnit.MINUTES).build())
    }
}

class TravailIcone(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        IconeDuMoment.essayer(applicationContext)
        // le réveil de la prochaine plage est vérifié à chaque passage (s'il a été annulé par le téléphone)
        runCatching { IconeDuMoment.programmerProchainePlage(applicationContext) }
        return Result.success()
    }
}

/** Réveil de plage horaire, redémarrage du téléphone, mise à jour de Will of D, changement d'heure. */
class RecepteurIcone : BroadcastReceiver() {
    companion object { const val ACTION_PLAGE = "com.thousandlabs.willofd.ICONE_PLAGE" }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            ACTION_PLAGE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, "android.intent.action.QUICKBOOT_POWERON" -> {
                runCatching { IconeDuMoment.essayer(app) }
                runCatching { IconeDuMoment.programmer(app) }
            }
        }
    }
}
