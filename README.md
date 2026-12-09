# Will of D

Navigateur Android sécurisé et anti-publicité, avec téléchargement de vidéos et de chapitres complets vers Rio Poneglyph.

Édité par **Thousand Labs Games**. Application à usage personnel : aucun compte, aucune publicité, aucun pistage, aucun serveur.

Dépôt officiel : https://github.com/ThousandLabs-Games/Will-of-D

## Installation

1. Ouvrez la page [Releases](https://github.com/ThousandLabs-Games/Will-of-D/releases) depuis le téléphone.
2. Téléchargez le fichier `Will-of-D-x.y.z.apk` de la dernière version.
3. Ouvrez-le et autorisez l'installation si Android le demande.

Les mises à jour suivantes se font depuis l'application : Réglages → Mises à jour.

## Fonctionnalités

| Domaine | Contenu |
|---|---|
| Navigation | Onglets, onglets privés, favoris, historique, mode téléphone / ordinateur, recherche dans la page, masquage d'éléments |
| Protection | Publicités et pisteurs (EasyList, EasyPrivacy, Peter Lowe, liste intégrée), redirections non sollicitées, fenêtres surgissantes examinées sans connexion, service workers et WebSocket filtrés, boîtes de dialogue limitées, barre d'adresse anti-usurpation, calques invisibles, ouverture d'autres applications, HTTPS uniquement (contenu non chiffré refusé), anti-pistage, anti-empreinte (matériel, batterie, WebRTC) |
| Confidentialité | Historique, favoris, onglets et file chiffrés (AES-256-GCM, clé dans le Keystore matériel), onglets privés isolés et purgés avec clavier incognito, pont interne au nom aléatoire protégé par jeton, débogage des pages désactivé |
| Téléchargement | Vidéos (liens directs en blocs sur 16 connexions parallèles au plus, nombre de connexions adapté au débit réel pour les réseaux faibles, flux HLS chiffrés AES-128 compris, flux HLS et DASH à image et son séparés réunis en MP4, choix du son, reprise automatique après coupure), chapitres complets au format Rio Poneglyph avec, pour chaque planche, comparaison de toutes ses versions et récupération du fichier d'origine derrière les services d'images, continuité des suites, visionneuse intégrée et vérification avant l'envoi, retéléchargement à la demande de Rio Poneglyph avec remplacement de l'ancienne version |
| Repli progressif | Téléchargement classique, autre façon de se présenter au serveur, recherche du vrai lien dans une page reçue, récupération depuis la page, déblocage ciblé, puis constat clair |
| File | En série ou jusqu'à 4 en parallèle, notifications de progression, reprise après interruption |
| Rio Poneglyph | Zone privée invisible, échange local à sens unique réservé à la même signature, liste synchronisée |
| Sécurité | Verrouillage facultatif par code (4 à 12 chiffres, empreinte liée au Keystore matériel) ou empreinte de classe forte, attente anti-essais insensible à l'heure, aperçu masqué dans les récents, notifications discrètes ; mises à jour limitées au dépôt officiel avec signature confirmée |

## Échange avec Rio Poneglyph

Voir [FORMAT_PAGES.md](https://github.com/ThousandLabs-Games/Rio-Poneglyph/blob/main/FORMAT_PAGES.md) dans le dépôt de Rio Poneglyph. Les deux applications doivent être signées avec la même clé : les secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` et `KEY_PASSWORD` sont partagés au niveau de l'organisation.

Rio Poneglyph : https://github.com/ThousandLabs-Games/Rio-Poneglyph
