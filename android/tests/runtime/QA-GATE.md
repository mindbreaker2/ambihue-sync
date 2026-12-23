# AmbiHue : validation avant nouvelle alpha

Régression rapportée sur matériel réel (23 décembre 2026) : synchronisation absente, ajout HomeKit impossible. L'alpha 3 reste expérimentale et ne doit pas servir de référence fonctionnelle. Ne pas supprimer l'ancienne installation, modifier le réseau, ni démarrer deux contrôleurs sur la même zone Hue.

## Référence
- Comparer chaque fonctionnalité au code effectivement utilisé auparavant (checkout 0.8.3-homekit conservé sans modification), pas seulement à upstream HEAD.
- Inventorier les fonctionnalités et les fichiers locaux non suivis avant de constituer un fork. Ne jamais archiver ou publier clés, PIN, jetons, configuration utilisateur ou clés de signature.
- Package du fork distinct : appairage Philips/Hue et identité HomeKit propres. Pas de migration prétendue d'identités ou de credentials entre applications. Préserver la signature du fork pour ses mises à jour.

## Niveaux de preuve
| Niveau | Gate | Limites |
|---|---|---|
| 1 — logique | Fixtures reproductibles des vraies fonctions : état Ambilight explicite et absent, flux noir/non noir, sources processed/measured, géométrie des zones, profils, calibration. | Pas de socket ni d'Android. |
| 2 — protocole | Mocks Philips et Hue locaux, vraies requêtes clientes/service, démarrage puis réception des trames et émission RGB, black/off et reprise, erreurs/reconnexion, refus des entrées invalides, confidentialité des traces. | Le mock n'est pas le firmware réel. DTLS doit être attesté séparément, pas seulement encodage de paquets. |
| 3 — APK Android | Build debug, installation sur Android TV émulé, lancement Leanback, navigation télécommande, persistance après relance, service start/stop, endpoints web authentifiés, défauts de configuration. Exécution CI isolée, sans secrets ni déploiement. | Ne reproduit pas Philips JointSpace, pont physique, iPhone HomeKit. |
| 4 — matériel | Tester le fork séparément, ancienne app arrêtée : zone Hue détectée, sync réelle, transitions clair/noir, perte et retour réseau, mesure film/jeu, ajout HomeKit, commande ON/OFF et reconnexion après relance. | Un contrôle sur un vrai modèle ne prouve pas tous les modèles Philips. |

## Règles de publication
- Toute défaillance observable ferme le gate correspondant. Les tests qui ne tournent pas ne sont pas des passes.
- Recette exacte : SHA source + SHA APK, version du SDK, logs limités à des métadonnées non sensibles, résultat pour chaque cas. Certificat identique à la préversion précédente, zipalign et apksigner.
- Pas de build release ni de tag automatiques à partir d'une branche de tests. Une préversion corrective peut être fournie avec la liste exacte des validations acquises et des essais matériels encore à faire, jamais annoncée opérationnelle sur TV sans preuve.
- Les tests Android/CI doivent être exécutés hors serveur de production si leur coût n'est pas compatible avec Stremio. Pas de VM permanente sur le Mac mini M4 16 Gio.
