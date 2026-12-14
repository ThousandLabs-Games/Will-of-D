## Will of D 1.12.0

- L'icône change enfin toute seule à chaque plage horaire : un réveil Android à l'heure pile (même en mode économie), reprogrammé après un redémarrage, une mise à jour ou un changement d'heure. Plus besoin de la changer à la main.
- Will of D laissée ouverte en arrière-plan : la nouvelle icône s'affiche à la prochaine extinction de l'écran, ou après 10 minutes sans y revenir. Jamais quand Will of D est à l'écran, pendant un téléchargement ou avec des onglets privés ouverts ; vos onglets sont rouverts ensuite.
- Réglages, « Icône de l'application » : nouveau bouton « Autoriser en arrière-plan », indispensable sur les téléphones Tecno, Infinix et itel, dont le gestionnaire de batterie bloque les réveils des applications.

## Will of D 1.11.0

- Réseau faible : Will of D adapte désormais le nombre de connexions au débit réel. Il démarre prudemment, en ajoute tant que la vitesse augmente, et en retire dès que des connexions expirent ou sont coupées. Sur un Wi-Fi qui capte mal, les téléchargements avancent au lieu de rester bloqués.
- Sur une bonne connexion, rien ne change : jusqu'à 16 connexions pour une vidéo classique et 12 morceaux à la fois pour une vidéo en streaming.
- L'avancement bouge octet par octet, même pendant un morceau lent, et affiche la vitesse actuelle ; « réseau lent » s'affiche quand le débit est faible.
- Plus de patience face aux coupures : davantage de nouveaux essais, de plus en plus espacés, et la partie déjà reçue d'un bloc est toujours gardée.

## Will of D 1.10.0

- Nouveau sens de lecture « Comme sur le site », proposé par défaut : Will of D enregistre la présentation des planches sur le site (largeur, position, espaces, couleur de fond, défilement ou page par page).
- Dans Rio Poneglyph 1.8, ces chapitres s'ouvrent dans le mode « Comme sur le site », qui reproduit cette présentation.
- Astuce : faites défiler le chapitre jusqu'en bas avant de rechercher les planches, pour que la présentation enregistrée soit complète.

## Will of D 1.9.0

- Toutes les qualités, comme dans Aloha : sur les sites qui servent l'image et le son séparément (cas fréquent), Will of D propose désormais chaque qualité, télécharge l'image et le son, puis les réunit en un seul fichier MP4, sans perte.
- Choix du son quand le site en propose plusieurs (version originale, version française…).
- Vidéos DASH (fichiers .mpd) prises en charge : choix de la qualité, image et son réunis.
- Quand une seule qualité est trouvée, la raison exacte s'affiche (accès refusé, lecteur qui n'a chargé qu'une qualité…).
- Liste des vidéos repérées plus claire : la vraie vidéo d'abord ; publicités, aperçus et morceaux de la même vidéo (chaque qualité, piste de son) sont rangés à part, sous « Afficher les autres éléments repérés ».

## Will of D 1.8.0

- Visionneuse intégrée : touchez un téléchargement terminé pour le regarder dans Will of D (planches avec leurs dimensions réelles, ou vidéo avec sa résolution) avant de l'envoyer à Rio Poneglyph.
- Nouveau réglage « Vérifier avant d'envoyer à Rio Poneglyph » : les téléchargements terminés attendent dans « À vérifier », puis vous les envoyez ou les supprimez. Désactivé, tout part directement comme avant.
- Retéléchargement depuis Rio Poneglyph : Will of D ouvre un onglet par élément choisi dans le coffre, sur sa page d'origine ou sur une recherche. Le titre, la série et le numéro sont repris, et la nouvelle version remplace l'ancienne dans Rio Poneglyph.
- Ces demandes ne sont acceptées que de Rio Poneglyph, avec la même signature, et jamais derrière l'écran de verrouillage. Aucun fichier du coffre n'est transmis.
- La page d'origine de chaque téléchargement est désormais transmise à Rio Poneglyph, pour pouvoir le retrouver plus tard.

## Will of D 1.7.0

- Planches en qualité maximale : pour chaque page, Will of D rassemble toutes les versions proposées par le site (images différées, srcset, balises picture, lien vers l'image complète), mesure leurs dimensions réelles et garde la plus grande.
- Fichier d'origine retrouvé derrière les services d'images : Cloudflare, Cloudinary, Next.js, Nuxt, proxys WordPress (i0.wp.com), wsrv, Blogger et Google, Shopify, Imgur, Wix, X (Twitter) et Webtoon, en plus des miniatures WordPress (« -800x1200 », « -scaled ») et des paramètres de taille ou de qualité.
- Formats d'origine (JPEG, PNG) demandés en priorité, sans les conversions allégées que certains serveurs font à la volée ; une planche encore étroite est redemandée en se présentant comme un ordinateur à grand écran haute densité.
- Sites qui bloquent : la récupération depuis la page compare elle aussi toutes les versions et garde la plus grande ; la copie de l'image affichée ne sert plus qu'en dernier recours.
- Dimensions de chaque planche affichées pendant le téléchargement, et notification de fin qui signale les planches que le site ne propose qu'en basse définition (un autre site fera alors mieux).

## Will of D 1.6.0

- Choix de la qualité plus complet, comme dans Aloha : Will of D lit les sources annoncées par le lecteur du site (480p, 720p, 1080p…), même quand elles sont sur un autre serveur.
- Les listes de qualités sont aussi reconnues à leur contenu, même quand leur adresse ne se termine pas par « .m3u8 ».
- Quand seule une qualité est repérée, Will of D cherche la liste complète à ses adresses habituelles, et réessaie avec les cookies du serveur vidéo si celui-ci refuse.
- Une seule qualité trouvée : un conseil s'affiche pour faire apparaître les autres depuis le lecteur du site.

## Will of D 1.5.0

- Téléchargements encore plus rapides : une vidéo classique est découpée en petits blocs récupérés par 16 connexions à la fois et écrits directement à leur place (plus d'assemblage final) ; une connexion lente ne retarde plus la fin.
- Les téléchargements déjà commencés en profitent aussi : ce qui a été reçu est gardé, seule la suite est découpée.
- Vidéos en streaming : 12 morceaux à la fois au lieu de 8.
- Site surchargé (trop de demandes à la fois) : Will of D patiente et réessaie au lieu d'abandonner.

## Will of D 1.4.0

- Choix de la qualité avant chaque téléchargement de vidéo (1080p, 720p, 480p…). Will of D retrouve toutes les qualités du site même quand son lecteur a démarré en basse qualité.
- Qualité proposée par défaut : 720p au maximum (réglable : meilleure, 1080p, 720p ou 480p au maximum).
- Fichiers vidéo directs : quand l'adresse indique une basse définition (360p…), Will of D vérifie si le site propose aussi 480p, 720p ou 1080p.

## Will of D 1.3.1

- Fini l'échec « le site a renvoyé une page web au lieu de la vidéo » au premier refus : Will of D réessaie en se présentant autrement (page complète comme provenance, puis cookies du seul serveur vidéo).
- Si le lien mène à une page (hébergeur, lecteur intégré), Will of D y cherche le vrai lien de la vidéo, fichier ou flux, et le télécharge directement, sur deux niveaux de page au plus.
- Message clair quand le site demande une vérification anti-robot ou qu'aucune vidéo n'est trouvée dans la page.

## Will of D 1.3.0

- Planches plus nettes : quand un site sert une version réduite d'une image (miniature, paramètres de taille ou de qualité), Will of D récupère d'abord la version pleine résolution, puis revient à l'image affichée si elle n'existe pas.
- Chapitre incomplet : s'il manque quelques pages (par exemple 2 sur 44), le bouton « Conserver les 42 pages obtenues » publie le chapitre avec ces pages au lieu d'un échec. « Réessayer » reste possible.

## Will of D 1.2.0

- Téléchargements bien plus rapides : une vidéo classique est récupérée par 8 connexions en même temps, et les vidéos en streaming 8 morceaux à la fois sur des connexions gardées ouvertes.
- Reprise automatique : après une coupure (Wi-Fi, mise en veille, application quittée), le téléchargement réessaie seul pendant plusieurs minutes et repart dès le retour du réseau.
- Nouveau bouton flottant « Télécharger » posé sur la page ; il se colore et affiche le nombre de vidéos dès qu'il en repère.
- Le bouton de la barre du bas ouvre maintenant directement l'écran Téléchargements, avec le nombre de téléchargements en cours.
- L'icône qui change selon l'heure attend la fin des téléchargements pour ne jamais les interrompre.

## Will of D 1.1.2

Corrections issues d'un test d'intrusion complet :

- Clavier incognito dans les onglets privés : le clavier n'apprend ni ne retient rien de ce qui est tapé, dans la barre d'adresse comme dans les formulaires des sites.
- Barre d'adresse : elle n'affiche une adresse qu'une fois la page réellement chargée ; un site piégé ne peut plus faire croire qu'il est un autre site.
- Boîtes de dialogue des sites limitées à 3 par page : fini les pièges en boucle, et une page ne peut plus empêcher de la quitter.
- Bloqueur étendu aux scripts d'arrière-plan des sites (service workers) et aux connexions WebSocket vers les pisteurs.
- Outils « Masquer un élément » et récupération des pages protégés par un jeton à usage unique : un site ne peut plus voler le jeton de Will of D.
- Téléchargements depuis un onglet privé : cookies de l'espace privé uniquement ; avec l'anti-pistage, aucun cookie envoyé à un site tiers et seule l'origine de la page transmise.
- Fichiers piégés refusés : page web déguisée en vidéo, flux vidéo démesuré, téléchargement sans fin qui remplirait le téléphone.
- Éléments masqués, sites sans bloqueur et suites de chapitres désormais chiffrés eux aussi.
- Lien envoyé par une autre application pendant le verrouillage : ouvert seulement après le déverrouillage ; une demande mal formée ne peut plus faire planter l'application.

## Will of D 1.1.1

- Anti-détection : le navigateur se présente aux sites comme Chrome, y compris dans les indices techniques (Client Hints), et non plus comme un moteur intégré à une application.

## Will of D 1.1.0

- Page d'accueil : le raccourci Thousand Labs Games est retiré (le site reste accessible dans À propos).
- Sécurité renforcée en profondeur : HTTPS uniquement, tout contenu non chiffré refusé dans les pages.
- Nouvelle option Anti-empreinte : matériel, batterie et WebRTC masqués aux sites.
- Historique, favoris, onglets et file de téléchargements chiffrés avec la clé matérielle du téléphone.
- Outils internes renommés à chaque lancement et protégés par un jeton secret : aucun site ne peut reconnaître ou imiter Will of D.
- Fenêtres surgissantes examinées sans aucune connexion au site visé ; onglets privés vraiment séparés, effacés même après une fermeture brutale.
- Verrouillage : code de 4 à 12 chiffres lié à la puce de sécurité, attente impossible à contourner en changeant l'heure, option « dès que vous quittez », aperçu masqué dans les applications récentes, notifications discrètes, protection contre les superpositions.
- Téléchargements limités aux adresses web, réseau local refusé depuis un site public, tailles plafonnées.
- Mises à jour : seul un fichier du dépôt officiel, dont la signature est confirmée, peut être installé.
- Échange avec Rio Poneglyph : signature de Rio Poneglyph contrôlée à chaque accès.
- Listes de blocage : connexion chiffrée obligatoire, contenu vérifié avant d'être appliqué.

## Will of D 1.0.1

- Quatre icônes au choix : D gravé, Boussole-bouclier, Stèle à la flamme et Lanterne de navire.
- Icône selon l'heure : vous choisissez les plages horaires et l'icône de chacune, donc l'ordre dans lequel elles se succèdent. Une icône fixe reste possible (Réglages, puis Icône de l'application).
- Guide « Comment faire » complété.

## Will of D 1.0.0

Première version de Will of D, navigateur sécurisé de Thousand Labs Games.

- Blocage renforcé des publicités et des pisteurs, des redirections non sollicitées, des fenêtres surgissantes et des calques invisibles, avec indication discrète en bas de l'écran.
- Onglets, onglets privés, favoris, historique, mode téléphone ou ordinateur, masquage d'éléments, recherche dans la page.
- Téléchargement de vidéos (liens directs et flux HLS) et de chapitres complets au format Rio Poneglyph, avec continuité des suites.
- Repli progressif face aux sites qui bloquent : téléchargement classique, récupération depuis la page, déblocage ciblé, puis constat clair.
- File en série ou en parallèle, notifications de progression, reprise après interruption.
- Zone privée reliée à sens unique à Rio Poneglyph, liste des téléchargements synchronisée automatiquement.
- Verrouillage facultatif par code ou empreinte, mises à jour intégrées depuis GitHub, guide « Comment faire ».

Dépôt officiel : https://github.com/ThousandLabs-Games/Will-of-D
