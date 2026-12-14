package com.thousandlabs.willofd.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Preview
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.thousandlabs.willofd.BuildConfig
import com.thousandlabs.willofd.R

private class Rubrique(val icone: ImageVector, val titre: String, val etapes: List<String>)

private val GUIDE = listOf(
    Rubrique(
        Icons.Outlined.Public, "Naviguer",
        listOf(
            "Touchez la barre d'adresse en haut, saisissez une adresse ou une recherche, puis validez.",
            "Le cadenas indique une connexion sécurisée. Le bouclier, à droite, montre le nombre d'éléments bloqués sur la page.",
            "En bas : page précédente, page suivante, accueil, onglets, téléchargements et menu. Sur une page, le bouton rond flottant sert à télécharger.",
            "Menu : nouvel onglet, onglet privé (ni historique ni cookies conservés), favoris, historique, mode ordinateur, recherche dans la page, partage."
        )
    ),
    Rubrique(
        Icons.Outlined.Shield, "Protection contre les publicités et les redirections",
        listOf(
            "Les publicités et pisteurs sont bloqués d'office. Si un site refuse ou contourne le blocage, le plus simple est de changer de site.",
            "Une redirection vers un autre site sans geste de votre part est bloquée. Une indication discrète apparaît en bas, avec « Autoriser » si c'était voulu.",
            "Les fenêtres surgissantes sont bloquées ; une fenêtre ouverte après votre appui sur un autre site peut être ouverte avec « Ouvrir ».",
            "Les calques invisibles posés sur les lecteurs vidéo sont retirés : touchez à nouveau pour lancer la vidéo.",
            "Interagir avec la page ou le lecteur (lecture, pause, plein écran) reste toujours possible.",
            "Pour un site qui ne fonctionne plus : bouclier, puis « Bloqueur actif sur ce site » désactivé."
        )
    ),
    Rubrique(
        Icons.Outlined.Security, "Sécurité et confidentialité",
        listOf(
            "HTTPS uniquement : les adresses passent en connexion chiffrée, et tout contenu non chiffré d'une page (image, script, vidéo) est refusé. Un certificat invalide bloque toujours la page.",
            "Anti-empreinte : les sites ne peuvent plus reconnaître votre téléphone d'une visite à l'autre par son matériel, sa batterie ou WebRTC (qui peut révéler votre adresse IP). Désactivez-la seulement si un appel vidéo dans le navigateur ne fonctionne pas.",
            "Anti-pistage : cookies tiers refusés, paramètres de pistage retirés des liens, signal « ne pas me pister » envoyé.",
            "Onglets privés : ils ont leur propre espace, séparé des onglets normaux, effacé à la fermeture du dernier onglet privé, et même au lancement suivant si l'application a été fermée brutalement. Le clavier n'y apprend ni ne retient rien de ce que vous tapez.",
            "Historique, favoris, onglets ouverts et file de téléchargements sont chiffrés sur le téléphone avec une clé enfermée dans sa puce de sécurité.",
            "Les fenêtres surgissantes sont examinées sans rien charger : le site visé ne reçoit aucune connexion tant que vous ne l'avez pas ouvert.",
            "Will of D change à chaque lancement le nom de ses outils internes dans les pages, et se présente comme Chrome : un site ne peut ni la reconnaître ni se faire passer pour elle.",
            "Les téléchargements n'acceptent que des adresses web, jamais un fichier du téléphone ni le réseau local depuis un site public.",
            "La barre d'adresse montre toujours le site réellement affiché. Un site qui ouvre plus de 3 boîtes de dialogue voit les suivantes refusées.",
            "Un lien envoyé par une autre application pendant que Will of D est verrouillée ne s'ouvre qu'après le déverrouillage.",
            "Pour aller plus loin : Paramètres du téléphone, Réseau, « DNS privé », puis saisissez dns.quad9.net. Vos recherches d'adresses sont alors chiffrées pour toutes les applications."
        )
    ),
    Rubrique(
        Icons.Outlined.TouchApp, "Masquer un élément gênant",
        listOf(
            "Menu, puis « Masquer un élément », ou bouclier, puis « Masquer un élément ».",
            "Touchez l'élément : il est encadré. « Élargir » choisit le bloc qui le contient.",
            "« Masquer » le cache sur tout le site, y compris aux prochaines visites.",
            "Pour tout réafficher : bouclier, puis « Réafficher les éléments masqués »."
        )
    ),
    Rubrique(
        Icons.Outlined.Movie, "Télécharger une vidéo",
        listOf(
            "Ouvrez la page de la vidéo et lancez la lecture quelques secondes : le flux est alors repéré.",
            "Touchez le bouton rond flottant sur la page : il se colore et affiche le nombre de vidéos repérées.",
            "Choisissez la vidéo, vérifiez le titre, la série et le numéro d'épisode, puis « Télécharger ».",
            "Choisissez aussi la qualité (1080p, 720p, 480p…) : la qualité proposée suit le réglage « Qualité vidéo proposée » (720p au maximum par défaut).",
            "Si le site propose plusieurs sons (VO, VF…), choisissez-le sous « Son ». Quand l'image et le son sont servis séparément, Will of D télécharge les deux et les réunit en un seul fichier.",
            "Vidéos HLS et DASH prises en charge. Si une seule qualité est trouvée, la raison s'affiche juste en dessous.",
            "La vraie vidéo apparaît en premier. Publicités, aperçus et morceaux de la même vidéo sont rangés sous « Afficher les autres éléments repérés ».",
            "Si le site propose son propre lien de téléchargement, Will of D le prend en charge directement.",
            "Les vidéos protégées par DRM (plateformes payantes) ne peuvent pas être téléchargées."
        )
    ),
    Rubrique(
        Icons.AutoMirrored.Outlined.MenuBook, "Télécharger un chapitre (manga, webtoon)",
        listOf(
            "Ouvrez le chapitre et faites-le défiler jusqu'en bas pour charger toutes les planches.",
            "Bouton rond flottant sur la page, puis « Rechercher les planches de cette page ».",
            "Will of D compare toutes les versions de chaque planche (images différées, srcset, image complète, fichier d'origine derrière les services d'images) et garde la plus grande.",
            "Pendant le téléchargement, les dimensions de chaque planche s'affichent ; la notification de fin signale les planches que le site ne propose qu'en basse définition : un autre site peut alors faire mieux.",
            "S'il manque quelques pages, l'écran Téléchargements propose « Conserver les pages obtenues » : le chapitre est publié sans elles.",
            "Vérifiez le titre, la série, le numéro du chapitre et le sens de lecture, puis « Télécharger ».",
            "Sens « Comme sur le site » (proposé par défaut) : la présentation des planches sur le site est enregistrée, et Rio Poneglyph la reproduit à la lecture.",
            "Les pages sont enregistrées au format de Rio Poneglyph : images numérotées et fichier poneglyph.json.",
            "Une suite téléchargée plus tard (chapitre suivant, ou page 2 du même chapitre) s'enchaîne ou se regroupe proprement dans Rio Poneglyph, sans doublon."
        )
    ),
    Rubrique(
        Icons.Outlined.Preview, "Vérifier un téléchargement avant Rio Poneglyph",
        listOf(
            "Écran Téléchargements : touchez un élément terminé (ou l'icône en forme d'œil) pour l'ouvrir dans Will of D.",
            "Chapitre : les planches défilent avec leurs dimensions réelles en pixels. Vidéo : lecture avec sa résolution et sa durée.",
            "Réglages, « Vérifier avant d'envoyer à Rio Poneglyph » : chaque téléchargement terminé attend dans « À vérifier ». Icône d'envoi pour le confier à Rio Poneglyph, corbeille pour le supprimer.",
            "Réglage désactivé : les téléchargements partent directement vers Rio Poneglyph, comme avant."
        )
    ),
    Rubrique(
        Icons.Outlined.TravelExplore, "Retélécharger un élément depuis Rio Poneglyph",
        listOf(
            "Dans Rio Poneglyph, sélectionnez des vidéos ou des chapitres, puis « Retélécharger ».",
            "Will of D s'ouvre avec un onglet par élément : la page d'origine si elle est connue, sinon une recherche construite à partir des informations de la vidéo.",
            "Relancez le téléchargement dans la qualité voulue : le titre, la série et le numéro sont déjà remplis, et l'option « Remplacer dans Rio Poneglyph » est cochée.",
            "À la récupération, la nouvelle version prend la place de l'ancienne, qui part à la corbeille de Rio Poneglyph.",
            "Seule Rio Poneglyph, signée par Thousand Labs, peut envoyer ces demandes, et rien ne s'ouvre tant que Will of D est verrouillée."
        )
    ),
    Rubrique(
        Icons.Outlined.Security, "Quand un site bloque le téléchargement",
        listOf(
            "1. Will of D tente d'abord le téléchargement classique.",
            "Vidéo refusée ou page web reçue à la place : Will of D réessaie en se présentant autrement, puis cherche le vrai lien de la vidéo dans la page reçue (lecteur intégré, hébergeur).",
            "Si le site demande une vérification anti-robot, ouvrez la vidéo dans Will of D, laissez la vérification se terminer, puis relancez.",
            "2. Si le site résiste, les pages sont reprises depuis la page ouverte, après neutralisation des scripts gênants. Gardez la page ouverte pendant ce temps.",
            "3. Dans le panneau de téléchargement, « Débloquer la page et chercher à nouveau » rétablit le clic droit, retire les calques et relance le lecteur.",
            "Si le site résiste encore, un constat clair s'affiche : mieux vaut passer à un autre site.",
            "Ces contournements sont ciblés et se désactivent dans les Réglages."
        )
    ),
    Rubrique(
        Icons.Outlined.Queue, "Téléchargements en série ou en parallèle",
        listOf(
            "Ajoutez autant de vidéos et de chapitres que vous le souhaitez : ils entrent dans la file.",
            "Écran Téléchargements : « En série » télécharge un élément à la fois ; 2, 3 ou 4 en parallèle vont plus vite.",
            "Chaque téléchargement a sa notification de progression. Pause, reprise, annulation et nouvel essai sont possibles.",
            "Un téléchargement interrompu (réseau, redémarrage) reprend là où il s'était arrêté. Après une coupure, Will of D réessaie seul et repart dès le retour du réseau.",
            "Le bouton Téléchargements de la barre du bas ouvre la file ; un nombre indique les téléchargements en cours.",
            "Les vidéos sont récupérées par plusieurs connexions en même temps quand le site l'accepte (jusqu'à 16), y compris pour un téléchargement déjà commencé.",
            "Le nombre de connexions s'adapte au réseau : sur un Wi-Fi faible, Will of D en ouvre moins pour que chacune avance. La vitesse actuelle s'affiche dans l'avancement, avec la mention « réseau lent » si le débit est faible."
        )
    ),
    Rubrique(
        Icons.Outlined.Download, "Envoyer vers Rio Poneglyph",
        listOf(
            "Les téléchargements terminés restent dans la zone privée de Will of D, invisibles pour la Galerie et Google Files.",
            "Dans Rio Poneglyph : Importer, puis « Depuis Will of D ». Choisissez les éléments et leur dossier de destination (sous-dossiers compris), puis Récupérer.",
            "Chaque élément est chiffré dans le coffre, vérifié, puis disparaît automatiquement de Will of D, nom compris.",
            "L'échange se fait uniquement sur le téléphone, jamais par Internet, et seulement avec Rio Poneglyph signée par Thousand Labs. Rio Poneglyph n'envoie jamais rien vers Will of D."
        )
    ),
    Rubrique(
        Icons.Outlined.Lock, "Verrouillage (facultatif)",
        listOf(
            "Réglages, puis « Verrouillage par code » : choisissez un code de 4 à 12 chiffres (6 ou plus est conseillé).",
            "Choisissez quand verrouiller : seulement à l'ouverture, après 5 ou 30 minutes d'absence, ou dès que vous quittez l'application.",
            "L'empreinte peut remplacer le code (capteur de classe forte utilisé en priorité).",
            "Après 5 codes faux, une attente croissante est imposée ; changer l'heure du téléphone ne la raccourcit pas. Le code ne peut être essayé que sur ce téléphone.",
            "Tant que le verrouillage est actif, l'aperçu de Will of D est masqué dans les applications récentes et les notifications n'affichent jamais ce qui est téléchargé.",
            "Le verrouillage se désactive à tout moment, après saisie du code actuel."
        )
    ),
    Rubrique(
        Icons.Outlined.PhoneAndroid, "Réglages conseillés sur Tecno Spark 40 (HiOS)",
        listOf(
            "Autorisez les notifications de Will of D à la première demande.",
            "Phone Master, puis gestion du démarrage automatique : autorisez Will of D.",
            "Paramètres, Batterie, Will of D : choisissez « Aucune restriction », sinon HiOS coupe les téléchargements écran éteint.",
            "Dans les applications récentes, verrouillez Will of D (cadenas) pour qu'elle ne soit pas fermée lors du nettoyage.",
            "Mettez à jour « Android System WebView » et Chrome depuis le Play Store : le moteur de navigation en dépend."
        )
    ),
    Rubrique(
        Icons.Outlined.Palette, "Changer l'icône selon l'heure",
        listOf(
            "Réglages, puis « Icône de l'application ». Quatre icônes : D gravé, Boussole-bouclier, Stèle à la flamme, Lanterne de navire.",
            "« Selon l'heure » : pour chaque plage, touchez l'heure de début pour la changer, puis l'icône pour la choisir. Elles se succèdent dans cet ordre au fil de la journée.",
            "Ajoutez ou retirez des plages à votre guise ; « Par défaut » rétablit 6 h, 12 h, 18 h et 21 h.",
            "Vous pouvez aussi garder une seule icône en permanence.",
            "L'icône change toute seule à l'heure de chaque plage, sans ouvrir Will of D, même après un redémarrage du téléphone.",
            "Si Will of D est restée ouverte en arrière-plan, le changement attend la prochaine extinction de l'écran (ou 10 minutes sans y revenir), jamais pendant un téléchargement ni avec des onglets privés ouverts. Vos onglets sont rouverts ensuite.",
            "« Appliquer maintenant » la change tout de suite en fermant l'application.",
            "Sur un téléphone Tecno : touchez « Autoriser en arrière-plan » sur cet écran, activez le démarrage automatique de Will of D dans Phone Master et évitez de la « nettoyer », sinon le téléphone bloque ses réveils."
        )
    ),
    Rubrique(
        Icons.Outlined.SystemUpdate, "Mettre à jour Will of D",
        listOf(
            "Réglages, puis Mises à jour : la recherche est automatique.",
            "Touchez Télécharger puis Installer. La signature est vérifiée avant l'installation.",
            "La mise à jour s'installe par-dessus l'application : réglages, favoris et téléchargements sont conservés."
        )
    )
)

private class Version(val numero: String, val points: List<String>)

private val NOUVEAUTES = listOf(
    Version(
        "1.12.0",
        listOf(
            "L'icône change enfin toute seule à chaque plage horaire : un réveil Android à l'heure pile (même en mode économie), reprogrammé après un redémarrage, une mise à jour ou un changement d'heure. Plus besoin de la changer à la main.",
            "Will of D laissée ouverte en arrière-plan : la nouvelle icône s'affiche à la prochaine extinction de l'écran, ou après 10 minutes sans y revenir. Jamais quand Will of D est à l'écran, pendant un téléchargement ou avec des onglets privés ouverts ; vos onglets sont rouverts ensuite.",
            "Réglages, « Icône de l'application » : nouveau bouton « Autoriser en arrière-plan », indispensable sur les téléphones Tecno, Infinix et itel, dont le gestionnaire de batterie bloque les réveils des applications."
        )
    ),
    Version(
        "1.11.0",
        listOf(
            "Réseau faible : Will of D adapte désormais le nombre de connexions au débit réel. Il démarre prudemment, en ajoute tant que la vitesse augmente, et en retire dès que des connexions expirent ou sont coupées. Sur un Wi-Fi qui capte mal, les téléchargements avancent au lieu de rester bloqués.",
            "Sur une bonne connexion, rien ne change : jusqu'à 16 connexions pour une vidéo classique et 12 morceaux à la fois pour une vidéo en streaming.",
            "L'avancement bouge octet par octet, même pendant un morceau lent, et affiche la vitesse actuelle ; « réseau lent » s'affiche quand le débit est faible.",
            "Plus de patience face aux coupures : davantage de nouveaux essais, de plus en plus espacés, et la partie déjà reçue d'un bloc est toujours gardée."
        )
    ),
    Version(
        "1.10.0",
        listOf(
            "Nouveau sens de lecture « Comme sur le site », proposé par défaut : Will of D enregistre la présentation des planches sur le site (largeur, position, espaces, couleur de fond, défilement ou page par page).",
            "Dans Rio Poneglyph 1.8, ces chapitres s'ouvrent dans le mode « Comme sur le site », qui reproduit cette présentation.",
            "Astuce : faites défiler le chapitre jusqu'en bas avant de rechercher les planches, pour que la présentation enregistrée soit complète."
        )
    ),
    Version(
        "1.9.0",
        listOf(
            "Toutes les qualités, comme dans Aloha : sur les sites qui servent l'image et le son séparément (cas fréquent), Will of D propose désormais chaque qualité, télécharge l'image et le son, puis les réunit en un seul fichier MP4, sans perte.",
            "Choix du son quand le site en propose plusieurs (version originale, version française…).",
            "Vidéos DASH (fichiers .mpd) prises en charge : choix de la qualité, image et son réunis.",
            "Quand une seule qualité est trouvée, la raison exacte s'affiche (accès refusé, lecteur qui n'a chargé qu'une qualité…).",
            "Liste des vidéos repérées plus claire : la vraie vidéo d'abord ; publicités, aperçus et morceaux de la même vidéo (chaque qualité, piste de son) sont rangés à part, sous « Afficher les autres éléments repérés »."
        )
    ),
    Version(
        "1.8.0",
        listOf(
            "Visionneuse intégrée : touchez un téléchargement terminé pour le regarder dans Will of D (planches avec leurs dimensions réelles, ou vidéo avec sa résolution) avant de l'envoyer à Rio Poneglyph.",
            "Nouveau réglage « Vérifier avant d'envoyer à Rio Poneglyph » : les téléchargements terminés attendent dans « À vérifier », puis vous les envoyez ou les supprimez. Désactivé, tout part directement comme avant.",
            "Retéléchargement depuis Rio Poneglyph : Will of D ouvre un onglet par élément choisi dans le coffre, sur sa page d'origine ou sur une recherche. Le titre, la série et le numéro sont repris, et la nouvelle version remplace l'ancienne dans Rio Poneglyph.",
            "Ces demandes ne sont acceptées que de Rio Poneglyph, avec la même signature, et jamais derrière l'écran de verrouillage. Aucun fichier du coffre n'est transmis.",
            "La page d'origine de chaque téléchargement est désormais transmise à Rio Poneglyph, pour pouvoir le retrouver plus tard."
        )
    ),
    Version(
        "1.7.0",
        listOf(
            "Planches en qualité maximale : pour chaque page, Will of D rassemble toutes les versions proposées par le site (images différées, srcset, balises picture, lien vers l'image complète), mesure leurs dimensions réelles et garde la plus grande.",
            "Fichier d'origine retrouvé derrière les services d'images : Cloudflare, Cloudinary, Next.js, Nuxt, proxys WordPress (i0.wp.com), wsrv, Blogger et Google, Shopify, Imgur, Wix, X (Twitter) et Webtoon, en plus des miniatures WordPress (« -800x1200 », « -scaled ») et des paramètres de taille ou de qualité.",
            "Formats d'origine (JPEG, PNG) demandés en priorité, sans les conversions allégées que certains serveurs font à la volée ; une planche encore étroite est redemandée en se présentant comme un ordinateur à grand écran haute densité.",
            "Sites qui bloquent : la récupération depuis la page compare elle aussi toutes les versions et garde la plus grande ; la copie de l'image affichée ne sert plus qu'en dernier recours.",
            "Dimensions de chaque planche affichées pendant le téléchargement, et notification de fin qui signale les planches que le site ne propose qu'en basse définition (un autre site fera alors mieux)."
        )
    ),
    Version(
        "1.6.0",
        listOf(
            "Choix de la qualité plus complet, comme dans Aloha : Will of D lit les sources annoncées par le lecteur du site (480p, 720p, 1080p…), même quand elles sont sur un autre serveur.",
            "Les listes de qualités sont aussi reconnues à leur contenu, même quand leur adresse ne se termine pas par « .m3u8 ».",
            "Quand seule une qualité est repérée, Will of D cherche la liste complète à ses adresses habituelles, et réessaie avec les cookies du serveur vidéo si celui-ci refuse.",
            "Une seule qualité trouvée : un conseil s'affiche pour faire apparaître les autres depuis le lecteur du site."
        )
    ),
    Version(
        "1.5.0",
        listOf(
            "Téléchargements encore plus rapides : une vidéo classique est découpée en petits blocs récupérés par 16 connexions à la fois et écrits directement à leur place (plus d'assemblage final) ; une connexion lente ne retarde plus la fin.",
            "Les téléchargements déjà commencés en profitent aussi : ce qui a été reçu est gardé, seule la suite est découpée.",
            "Vidéos en streaming : 12 morceaux à la fois au lieu de 8.",
            "Site surchargé (trop de demandes à la fois) : Will of D patiente et réessaie au lieu d'abandonner."
        )
    ),
    Version(
        "1.4.0",
        listOf(
            "Choix de la qualité avant chaque téléchargement de vidéo (1080p, 720p, 480p…). Will of D retrouve toutes les qualités du site même quand son lecteur a démarré en basse qualité.",
            "Qualité proposée par défaut : 720p au maximum (réglable : meilleure, 1080p, 720p ou 480p au maximum).",
            "Fichiers vidéo directs : quand l'adresse indique une basse définition (360p…), Will of D vérifie si le site propose aussi 480p, 720p ou 1080p."
        )
    ),
    Version(
        "1.3.1",
        listOf(
            "Fini l'échec « le site a renvoyé une page web au lieu de la vidéo » au premier refus : Will of D réessaie en se présentant autrement (page complète comme provenance, puis cookies du seul serveur vidéo).",
            "Si le lien mène à une page (hébergeur, lecteur intégré), Will of D y cherche le vrai lien de la vidéo, fichier ou flux, et le télécharge directement, sur deux niveaux de page au plus.",
            "Message clair quand le site demande une vérification anti-robot ou qu'aucune vidéo n'est trouvée dans la page."
        )
    ),
    Version(
        "1.3.0",
        listOf(
            "Planches plus nettes : quand un site sert une version réduite d'une image (miniature, paramètres de taille ou de qualité), Will of D récupère d'abord la version pleine résolution, puis revient à l'image affichée si elle n'existe pas.",
            "Chapitre incomplet : s'il manque quelques pages (par exemple 2 sur 44), le bouton « Conserver les 42 pages obtenues » publie le chapitre avec ces pages au lieu d'un échec. « Réessayer » reste possible."
        )
    ),
    Version(
        "1.2.0",
        listOf(
            "Téléchargements bien plus rapides : une vidéo classique est récupérée par 8 connexions en même temps, et les vidéos en streaming 8 morceaux à la fois sur des connexions gardées ouvertes.",
            "Reprise automatique : après une coupure (Wi-Fi, mise en veille, application quittée), le téléchargement réessaie seul pendant plusieurs minutes et repart dès le retour du réseau.",
            "Nouveau bouton flottant « Télécharger » posé sur la page ; il se colore et affiche le nombre de vidéos dès qu'il en repère.",
            "Le bouton de la barre du bas ouvre maintenant directement l'écran Téléchargements, avec le nombre de téléchargements en cours.",
            "L'icône qui change selon l'heure attend la fin des téléchargements pour ne jamais les interrompre."
        )
    ),
    Version(
        "1.1.2",
        listOf(
            "Clavier incognito dans les onglets privés : le clavier n'apprend ni ne retient rien de ce qui est tapé, dans la barre d'adresse comme dans les formulaires des sites.",
            "Barre d'adresse : elle n'affiche une adresse qu'une fois la page réellement chargée ; un site piégé ne peut plus faire croire qu'il est un autre site.",
            "Boîtes de dialogue des sites limitées à 3 par page : fini les pièges en boucle, et une page ne peut plus empêcher de la quitter.",
            "Bloqueur étendu aux scripts d'arrière-plan des sites (service workers) et aux connexions WebSocket vers les pisteurs.",
            "Outils « Masquer un élément » et récupération des pages protégés par un jeton à usage unique : un site ne peut plus voler le jeton de Will of D.",
            "Téléchargements depuis un onglet privé : cookies de l'espace privé uniquement ; avec l'anti-pistage, aucun cookie envoyé à un site tiers et seule l'origine de la page transmise.",
            "Fichiers piégés refusés : page web déguisée en vidéo, flux vidéo démesuré, téléchargement sans fin qui remplirait le téléphone.",
            "Éléments masqués, sites sans bloqueur et suites de chapitres désormais chiffrés eux aussi.",
            "Lien envoyé par une autre application pendant le verrouillage : ouvert seulement après le déverrouillage ; une demande mal formée ne peut plus faire planter l'application."
        )
    ),
    Version(
        "1.1.1",
        listOf(
            "Anti-détection : le navigateur se présente aux sites comme Chrome, y compris dans les indices techniques (Client Hints), et non plus comme un moteur intégré à une application."
        )
    ),
    Version(
        "1.1.0",
        listOf(
            "Page d'accueil : le raccourci Thousand Labs Games est retiré (le site reste accessible dans À propos).",
            "Sécurité renforcée en profondeur : HTTPS uniquement, tout contenu non chiffré refusé dans les pages.",
            "Nouvelle option Anti-empreinte : matériel, batterie et WebRTC masqués aux sites.",
            "Historique, favoris, onglets et file de téléchargements chiffrés avec la clé matérielle du téléphone.",
            "Outils internes renommés à chaque lancement et protégés par un jeton secret : aucun site ne peut reconnaître ou imiter Will of D.",
            "Fenêtres surgissantes examinées sans aucune connexion au site visé ; onglets privés vraiment séparés, effacés même après une fermeture brutale.",
            "Verrouillage : code de 4 à 12 chiffres lié à la puce de sécurité, attente impossible à contourner en changeant l'heure, option « dès que vous quittez », aperçu masqué dans les applications récentes, notifications discrètes, protection contre les superpositions.",
            "Téléchargements limités aux adresses web, réseau local refusé depuis un site public, tailles plafonnées.",
            "Mises à jour : seul un fichier du dépôt officiel, dont la signature est confirmée, peut être installé.",
            "Échange avec Rio Poneglyph : signature de Rio Poneglyph contrôlée à chaque accès.",
            "Listes de blocage : connexion chiffrée obligatoire, contenu vérifié avant d'être appliqué."
        )
    ),
    Version(
        "1.0.1",
        listOf(
            "Quatre icônes au choix : D gravé, Boussole-bouclier, Stèle à la flamme et Lanterne de navire.",
            "Icône selon l'heure : vous choisissez les plages horaires et l'icône de chacune, donc l'ordre dans lequel elles se succèdent. Une icône fixe reste possible.",
            "Guide « Comment faire » complété."
        )
    ),
    Version(
        "1.0.0",
        listOf(
            "Première version de Will of D, navigateur sécurisé de Thousand Labs Games.",
            "Blocage renforcé des publicités et des pisteurs, des redirections non sollicitées, des fenêtres surgissantes et des calques invisibles, avec indication discrète en bas de l'écran.",
            "Onglets, onglets privés, favoris, historique, mode téléphone ou ordinateur, masquage d'éléments, recherche dans la page.",
            "Téléchargement de vidéos (liens directs et flux HLS) et de chapitres complets au format Rio Poneglyph, avec continuité des suites.",
            "Repli progressif face aux sites qui bloquent : téléchargement classique, récupération depuis la page, déblocage ciblé, puis constat clair.",
            "File en série ou en parallèle, notifications de progression, reprise après interruption.",
            "Zone privée reliée à sens unique à Rio Poneglyph, liste des téléchargements synchronisée automatiquement.",
            "Verrouillage facultatif par code ou empreinte, mises à jour intégrées depuis GitHub, guide « Comment faire »."
        )
    )
)

@Composable
fun EcranGuide(onRetour: () -> Unit) {
    EcranSecondaire("Comment faire", onRetour) { marges ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(marges)
        ) {
            items(GUIDE, key = { it.titre }) { r ->
                var ouvert by remember { mutableStateOf(false) }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                        .clickable { ouvert = !ouvert }
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(r.icone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(14.dp))
                            Text(r.titre, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Icon(if (ouvert) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                        }
                        if (ouvert) {
                            Spacer(Modifier.height(10.dp))
                            r.etapes.forEach { e ->
                                Text(
                                    e,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EcranNouveautes(onRetour: () -> Unit) {
    EcranSecondaire("Nouveautés", onRetour) { marges ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(marges)
        ) {
            items(NOUVEAUTES, key = { it.numero }) { v ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Version ${v.numero}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(8.dp))
                        v.points.forEach { p ->
                            Text(p, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 3.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EcranAPropos(onRetour: () -> Unit) {
    val contexte = LocalContext.current
    EcranSecondaire("À propos", onRetour) { marges ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .padding(marges)
                .padding(24.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color(0xFF0F1B3D))
            ) {
                Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(120.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("Will of D", style = MaterialTheme.typography.headlineSmall)
            Text("Version ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Thousand Labs Games", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(16.dp))
            Text(
                "Navigateur sécurisé et anti-publicité, avec téléchargement de vidéos et de chapitres vers Rio Poneglyph. Aucun compte, aucune publicité, aucun pistage, aucun serveur : tout reste sur le téléphone.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            TextButton(onClick = { ouvrirLien(contexte, URL_DEPOT) }) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Dépôt officiel de Will of D")
            }
            TextButton(onClick = { ouvrirLien(contexte, URL_RIO) }) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Rio Poneglyph")
            }
            TextButton(onClick = { ouvrirLien(contexte, URL_SITE) }) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Site de Thousand Labs Games")
            }
        }
    }
}
