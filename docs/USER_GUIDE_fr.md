# Guide d'utilisation ZoomArt

Pour la **version de développement actuelle 0.7.0**. Nécessite Android 8.0 ou ultérieur. Un stylet sensible à la pression tel qu'un S Pen est recommandé ; le tracé au doigt peut être activé dans les Paramètres. Survoler la toile avec un S Pen affiche un réticule de taille en direct.

Ouvrez le **Guide d'utilisation** depuis l'écran d'accueil pour lire ces instructions hors ligne en **anglais**, **espagnol**, **français** ou **arabe**. Utilisez **Sujets** pour accéder directement à un chapitre et **Retour** pour revenir à l'accueil.

## Votre premier dessin

1. Ouvrez **ZoomArt**. Choisissez **Nouveau** sur l'écran d'accueil. Si une session existe déjà, confirmez après avoir lu le message de sauvegarde.
2. Touchez **Outils rapides** sur la barre supérieure pour accéder aux brosses **Récentes et fréquentes** ou à vos **Favoris épinglés**, ou parcourez les catégories de la **Palette gauche** (**Crayon**, **Copic**, **Peinture**, **Estompe**, **Studio**) regroupant les 25 brosses intégrées.
3. Dessinez au stylet. Un doigt déplace la toile et deux doigts effectuent le zoom/la rotation (ou naviguent avec deux doigts si le dessin au doigt est activé).
4. Glissez le **Brush Puck** horizontalement pour la taille et verticalement pour l'opacité, ou touchez son centre pour lancer votre action configurée (bascule Gomme par défaut).
5. Glissez le quartier **Fichier** du **Lagon** pour enregistrer la session en cours, ouvrez **Votre studio → Enregistrer copie** pour créer un jalon nommé puis touchez la carte de ce projet dans **Votre studio** pour ouvrir son menu et choisir **Exporter une archive portable** (fichier `.zoomart`).

## Espace hybride et personnalisation complète du HUD

- **Barre flottante supérieure (personnalisable) :** Comporte par défaut **Masquer/Afficher**, **Outils rapides**, **Annuler**, **Rétablir**, **Sélectionner**, **Calques**, **Supprimer** contextuel (en mode Sélection) et **Plus**. Sur téléphone compact ou écran scindé, la barre défile horizontalement sans couper les boutons.
- **Pop-up Outils rapides & Favoris :** Touchez **Outils rapides** pour ouvrir la carte flottante : épinglez vos brosses préférées avec ☆/★, réordonnez-les par glisser-déposer (`≡`) ou via ↑/↓, réglez le nombre d'outils récents/fréquents (**4 à 8** avec −/+), et accédez d'un geste à **Modifier / Brush Studio** ou au bouton d'engrenage de personnalisation.
- **Feuille de personnalisation des barres & HUD :** Accessible via **Paramètres → Personnaliser barres et HUD**, **Plus → Personnaliser**, l'engrenage Outils rapides ou un appui long. Configurez **Barre supérieure**, **Palette gauche**, **Lagon** et **Brush Puck** : placement (**HUD**, **Modale** ou **Masqué** avec garde anti-verrouillage), réorganisation par glisser ou ↑/↓, **Action au centre du Puck**, visibilité de la palette gauche et réinitialisation par onglet ou globale.
- **Lagon radial, Palette gauche déplaçable et Brush Puck double anneau :** Six quartiers tactiles et gestuels (inversibles à droite dans les Paramètres pour les gauchers), une poignée supérieure sur la **Palette gauche** pour la déplacer partout dans la fenêtre, ainsi qu'un sélecteur Couleur TSL intégré au Puck.

## Navigation, stylet et limites de zoom profond

| Entrée | Comportement par défaut |
|---|---|
| Tracé au stylet | Dessine ou édite avec pression, inclinaison, azimut et vélocité. |
| Survol stylet (S Pen) | Affiche un réticule proportionnel à la taille de la brosse ou de la gomme. |
| Un ou deux doigts | Un doigt panote ; deux doigts zooment et tournent (ou naviguent si le tracé au doigt est actif). |
| Appui long au stylet | Pose un repère de position et de niveau de zoom. |

ZoomArt enregistre les traits dans des repères locaux imbriqués (`LevelTree` / `Camera`) par parcours itératifs et tuiles asynchrones `512×512` (`RetainedTileCache`). Lors des changements rapides d'échelle, des tuiles de repli existantes sont composées sans latence pendant le calcul en arrière-plan et les niveaux voisins sont préchargés au repos. À très fort grossissement, l'indicateur passe en notation scientifique et avertit avant les seuils de sûreté (4 096 niveaux, profondeur 512, 200 000 objets, 1 000 000 points).

## Brush Studio, guides, symétrie et calques

**Custom Brush Studio** réunit 4 onglets (**Propriétés**, **Texture** avec 5 grains sans raccord, **Dynamique** avec courbes de Bézier interactives et **Mélange humide** incluant le mode **Glacis Copic** et variation TSB) avec bloc d'essai en direct et import/export JSON. Les **Guides** (règle, ellipse, pistolet français, grille de perspective), la **Symétrie radiale (2–16 axes)**, le **Trait prédictif (niveaux 1–5)** et le **Remplissage** opèrent en coordonnées de zoom infini. La pile de **Calques** offre 11 modes de fusion, **Verrouillage alpha**, **Masque d'écrêtage** et miniatures temps réel.

## Enregistrement, sauvegardes et export

Les sessions s'appuient sur une journalisation CRC32 (`SessionJournal`) et des écritures atomiques. Après une première sauvegarde manuelle (**Votre studio → Enregistrer copie** ou Lagon **Fichier → Enregistrer la session**) ou l'ouverture d'un dessin, l'enregistrement automatique toutes les 15 s met à jour ce même projet pour éviter toute perte ; **Nouveau** détache le projet précédent. **Votre studio** gère les jalons nommés (**Enregistrer copie**), la corbeille, le nettoyage des médias inutilisés et l'export/import d'archives portables `.zoomart` en tâche de fond (**Exporter une archive portable**). **Plus → PNG** et **Plus → Vidéo** génèrent des rendus exacts sans guides ni traits en cours.

## Paramètres, accessibilité et dépannage

ZoomArt prend en charge **l'anglais**, **l'espagnol**, **le français** et **l'arabe (RTL)** (y compris ce guide), s'adapte aux écrans scindés, aux polices agrandies (200 %) et à TalkBack / Switch Access, libère la mémoire sous contrainte (`onTrimMemory`), et conserve vos réglages de barres après redémarrage ou rotation.
