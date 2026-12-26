package org.dzrate.app.core

import java.util.Locale

/**
 * Tiny dependency-free localization layer (English, French, Arabic).
 * Keys are the English UI strings; templates use %s / %d placeholders.
 */
object Strings {
    const val EN = "en"
    const val FR = "fr"
    const val AR = "ar"

    @Volatile
    var lang: String = EN
        private set

    val isRtl: Boolean get() = lang == AR

    fun normalize(code: String?): String = when (code?.trim()?.lowercase(Locale.US)) {
        FR, AR, EN -> code.trim().lowercase(Locale.US)
        else -> EN
    }

    fun setLanguage(code: String?) {
        lang = normalize(code)
    }

    fun languageName(code: String): String = when (normalize(code)) {
        FR -> "Français"
        AR -> "العربية"
        else -> "English"
    }

    fun t(key: String, vararg args: Any?): String {
        val template = if (lang == EN) key else
            TRANSLATIONS[lang]?.get(key) ?: EXTRA_TRANSLATIONS[lang]?.get(key) ?: key
        if (args.isEmpty()) return template
        return try {
            String.format(Locale.US, template, *args)
        } catch (_: Exception) {
            template
        }
    }

    fun monthShort(month: Int): String {
        val idx = (month - 1).coerceIn(0, 11)
        return MONTHS[lang]?.get(idx) ?: MONTHS[EN]!![idx]
    }

    private val MONTHS = mapOf(
        EN to listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"),
        FR to listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc."),
        AR to listOf("جانفي", "فيفري", "مارس", "أفريل", "ماي", "جوان", "جويلية", "أوت", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")
    )

    private val LONG_EN = mapOf(
        "method" to ("Parallel rates are indicative Square Port-Saïd quotes from exchangedz.com " +
            "(multi-source average), with eurodz.com history, plus coursdevise.com " +
            "as fallback and cross-check. The offline seed includes the MIT-licensed " +
            "EUR/DZD 2016–2026 open dataset by Kadouci Abdelhak (sourced from " +
            "EuroDZD). Official rates are Bank of Algeria rates as republished by " +
            "the sources, including AllRatesToday BDA history (CC BY-NC 4.0; " +
            "non-commercial use, attribution). World currencies not published by the " +
            "Bank of Algeria are derived official-equivalent cross-rates: Bank of " +
            "Algeria official USD/DZD divided by the CC0 fawazahmed0 currency-api " +
            "USD cross rate (runtime only). They are estimates, not BoA publications, " +
            "and never overwrite direct official rates. USDT is the median Binance " +
            "P2P USDT/DZD buy and sell advert price (public API, runtime only). " +
            "RedotPay is an estimate: 1 USD ≈ 1 USDT, priced from the Binance P2P " +
            "USDT buy price; RedotPay card fees are not included and the app is not " +
            "affiliated with RedotPay. Gold is EXDZ per gram: 24K from " +
            "COMEX USD/oz × parallel USD/DZD ÷ 31.1035 g; 21K and 18K are 21/24 and " +
            "18/24 of 24K. The informal market is outside the legal exchange " +
            "framework — verify with a changer. Informational only, not financial " +
            "advice."),
        "privacy" to ("No accounts, no ads, no analytics and no third-party SDKs. Your database, " +
            "alerts and settings stay in app-private storage. Network access is used " +
            "only when you sync, contacting exchangedz.com, coursdevise.com, " +
            "eurodz.com, the CC0 fawazahmed0 currency-api CDN and Binance's public " +
            "P2P API over HTTPS. RedotPay's app or site is not contacted."),
        "license" to ("Bundled history sources: EUR/DZD open dataset by Kadouci Abdelhak " +
            "(MIT license, via Kaggle); Official central bank rates via " +
            "AllRatesToday (https://allratestoday.com) / Banque d'Algérie " +
            "(CC BY-NC 4.0, non-commercial with attribution). Runtime sources: " +
            "exchangedz.com, eurodz.com, coursdevise.com, fawazahmed0 currency-api " +
            "(CC0 1.0, world cross-rates), Binance P2P public API; " +
            "optional local imports are user-supplied. World cross-rates are " +
            "derived estimates, not Bank of Algeria publications. RedotPay is an " +
            "unaffiliated derived estimate. See ATTRIBUTION.md and " +
            "THIRD_PARTY_NOTICES.md for full terms. Open-source components: Plus " +
            "Jakarta Sans (OFL 1.1), Material Symbols Rounded (Apache 2.0). " +
            "The app is built natively on the Android SDK. " +
            "App source code is MIT-licensed (see LICENSE); bundled data stays " +
            "under the source terms above. Source data remains subject to each " +
            "site's terms.")
    )

    private val LONG_TR = mapOf(
        FR to mapOf(
            "method" to ("Les taux du marché parallèle sont des cotations indicatives de Square Port-Saïd " +
                "issues d'exchangedz.com (moyenne multi-sources), avec l'historique eurodz.com et " +
                "coursdevise.com comme secours et recoupement. La base hors ligne inclut le jeu de " +
                "données EUR/DZD 2016–2026 de Kadouci Abdelhak (licence MIT, source EuroDZD). Les " +
                "taux officiels sont ceux de la Banque d'Algérie republiés par les sources, dont " +
                "l'historique BDA d'AllRatesToday (CC BY-NC 4.0, usage non commercial, attribution). " +
                "Les autres devises mondiales non publiées par la Banque d'Algérie sont des taux " +
                "croisés équivalents officiels dérivés : USD/DZD officiel BoA divisé par le taux " +
                "croisé USD de fawazahmed0 currency-api (CC0, uniquement en ligne). Ce sont des " +
                "estimations, pas des publications BoA, et elles n'écrasent jamais un taux officiel " +
                "direct. L'or est coté par gramme : le 24K provient de COMEX USD/oz × USD/DZD parallèle ÷ " +
                "31,1035 g ; 21K et 18K valent 21/24 et 18/24 du 24K. Le marché informel est hors du " +
                "cadre légal — vérifiez auprès d'un changeur. Informations uniquement, pas un conseil " +
                "financier."),
            "privacy" to ("Aucun compte, aucune publicité, aucune analyse et aucun SDK tiers. Vos données, " +
                "alertes et réglages restent dans le stockage privé de l'application. Le réseau n'est " +
                "utilisé que lors de la synchronisation avec exchangedz.com, coursdevise.com, " +
                "eurodz.com, le CDN fawazahmed0 currency-api (CC0) et Binance P2P en HTTPS."),
            "license" to ("Sources historiques incluses : jeu de données EUR/DZD de Kadouci Abdelhak " +
                "(licence MIT, via Kaggle) ; taux officiels via AllRatesToday " +
                "(https://allratestoday.com) / Banque d'Algérie (CC BY-NC 4.0, usage non commercial " +
                "avec attribution). Sources en ligne : exchangedz.com, eurodz.com, coursdevise.com, " +
                "fawazahmed0 currency-api (CC0 1.0, taux croisés mondiaux), Binance P2P ; " +
                "les imports locaux sont fournis par l'utilisateur. Les taux croisés mondiaux sont " +
                "des estimations dérivées, pas des publications de la Banque d'Algérie. Voir " +
                "ATTRIBUTION.md et THIRD_PARTY_NOTICES.md pour les conditions complètes. Composants " +
                "open source : Plus Jakarta Sans (OFL 1.1), Material Symbols Rounded (Apache 2.0). " +
                "Code source de l'application sous licence MIT (voir LICENSE) ; les données incluses " +
                "restent soumises aux conditions ci-dessus. L'application est développée nativement " +
                "avec le SDK Android. Les données restent soumises aux conditions de chaque site.")
        ),
        AR to mapOf(
            "method" to ("أسعار السوق الموازية تقديرية من ساحة بور سعيد عبر exchangedz.com (متوسط عدة مصادر)، " +
                "مع سجل eurodz.com و coursdevise.com للاحتياط والمقارنة. تتضمن القاعدة دون اتصال مجموعة " +
                "بيانات EUR/DZD المفتوحة 2016–2026 لـ Kadouci Abdelhak (رخصة MIT، المصدر EuroDZD). الأسعار " +
                "الرسمية هي أسعار بنك الجزائر كما تنشرها المصادر، بما فيها سجل AllRatesToday BDA " +
                "(CC BY-NC 4.0، للاستخدام غير التجاري مع ذكر المصدر). تُشتق العملات العالمية غير المنشورة " +
                "من بنك الجزائر كأسعار تقاطع مكافئة رسمية: USD/DZD الرسمي مقسومًا على سعر تقاطع USD من " +
                "fawazahmed0 currency-api (رخصة CC0، أثناء التشغيل فقط). هي تقديرات وليست منشورات بنك " +
                "الجزائر ولا تستبدل الأسعار الرسمية المباشرة. يُحسب الذهب بالغرام: عيار 24 من " +
                "COMEX USD/oz × USD/DZD الموازي ÷ 31.1035 غ؛ عيار 21 و18 يمثلان 21/24 و18/24 من عيار 24. " +
                "السوق الموازية خارج الإطار القانوني — تحقق مع صراف. للمعلومات فقط وليست نصيحة مالية."),
            "privacy" to ("لا حسابات ولا إعلانات ولا تحليلات ولا حزم خارجية. تبقى قاعدة بياناتك وتنبيهاتك " +
                "وإعداداتك في التخزين الخاص بالتطبيق. يُستخدم الإنترنت فقط عند المزامنة مع " +
                "exchangedz.com و coursdevise.com و eurodz.com و fawazahmed0 currency-api (CC0) " +
                "و Binance P2P عبر HTTPS."),
            "license" to ("مصادر السجل المضمّنة: مجموعة EUR/DZD المفتوحة لـ Kadouci Abdelhak (رخصة MIT عبر " +
                "Kaggle)؛ الأسعار الرسمية عبر AllRatesToday (https://allratestoday.com) / بنك الجزائر " +
                "(CC BY-NC 4.0، استخدام غير تجاري مع ذكر المصدر). مصادر التشغيل: exchangedz.com و " +
                "eurodz.com و coursdevise.com و fawazahmed0 currency-api (CC0 1.0، أسعار تقاطع عالمية) " +
                "و Binance P2P؛ الاستيرادات المحلية من المستخدم. أسعار التقاطع العالمية تقديرات مشتقة " +
                "وليست منشورات بنك الجزائر. راجع ATTRIBUTION.md و " +
                "THIRD_PARTY_NOTICES.md للشروط الكاملة. مكونات مفتوحة المصدر: Plus Jakarta Sans " +
                "(OFL 1.1) و Material Symbols Rounded (Apache 2.0). شفرة التطبيق برخصة MIT (راجع " +
                "LICENSE)؛ تبقى البيانات المضمنة خاضعة للشروط أعلاه. التطبيق مبني أصليًا باستخدام " +
                "Android SDK. تبقى البيانات خاضعة لشروط كل موقع.")
        )
    )

    fun longText(key: String): String {
        if (lang == EN) return LONG_EN[key] ?: ""
        return LONG_TR[lang]?.get(key) ?: LONG_EN[key] ?: ""
    }

    // English key -> French / Arabic
    private val TRANSLATIONS: Map<String, Map<String, String>> = buildMap {
        put(FR, mapOfEntries(
            "Loading saved data…" to "Chargement des données enregistrées…",
            "Ready to sync — tap Sync to download rates and gold history" to "Prêt à synchroniser — appuyez sur Sync pour télécharger les taux et l'historique de l'or",
            "Data" to "Données",
            "Seeded data" to "Données initiales",
            "Syncing — fetching EXDZ + coursdevise…" to "Synchronisation — récupération EXDZ + coursdevise…",
            "Updating rates & history…" to "Mise à jour des taux et de l'historique…",
            "Another sync is already running" to "Une autre synchronisation est déjà en cours",
            "Rates up to date" to "Taux à jour",
            "A sync is already running" to "Une synchronisation est déjà en cours",
            "Sync failed · kept saved data" to "Échec de synchronisation · données conservées",
            "Copied to clipboard" to "Copié dans le presse-papiers",
            "Could not copy" to "Copie impossible",
            "Rate alerts on" to "Alertes de taux activées",
            "Rate alerts off" to "Alertes de taux désactivées",
            "Notification permission denied" to "Autorisation de notification refusée",
            "Test notification sent" to "Notification de test envoyée",
            "Could not send notification" to "Impossible d'envoyer la notification",
            "Haptic feedback on" to "Retour haptique activé",
            "Haptic feedback off" to "Retour haptique désactivé",
            "Threshold saved" to "Seuil enregistré",
            "Test notification — alerts will appear after sync." to "Notification de test — les alertes apparaîtront après synchronisation.",
            "Rate alerts" to "Alertes de taux",
            "Local alerts when daily move thresholds trigger" to "Alertes locales lorsque les seuils de variation quotidienne sont atteints",
            "Market" to "Marché",
            "History" to "Historique",
            "Converter" to "Convertisseur",
            "Alerts" to "Alertes",
            "Settings" to "Réglages",
            "DZ Rate" to "DZ Rate",
            "Square Port-Saïd · Official BoA" to "Square Port-Saïd · BoA officielle",
            "Sync" to "Sync",
            "Syncing" to "Synchro…",
            "Sync now" to "Synchroniser",
            "Loading saved rates…" to "Chargement des taux enregistrés…",
            "Opening your offline database. The screen is ready while data loads." to "Ouverture de la base hors ligne. L'écran est prêt pendant le chargement.",
            "No rates yet" to "Aucun taux pour l'instant",
            "Download the latest Square Port-Saïd and Bank of Algeria rates, plus gold history. An internet connection is needed for the first sync." to "Téléchargez les derniers taux de Square Port-Saïd et de la Banque d'Algérie, ainsi que l'historique de l'or. Une connexion Internet est nécessaire pour la première synchronisation.",
            "Sync failed" to "Échec de synchronisation",
            "Retry" to "Réessayer",
            "Notable moves" to "Variations notables",
            "Gold" to "Or",
            "DZD per gram" to "DZD par gramme",
            "Currencies" to "Devises",
            "per 1 unit in DZD" to "pour 1 unité en DZD",
            "Sources" to "Sources",
            "last fetched" to "dernière récupération",
            "No sources synced yet" to "Aucune source synchronisée",
            "Informational only · Not financial advice" to "Informations uniquement · Pas un conseil financier",
            "Informational only · not financial advice" to "Informations uniquement · pas un conseil financier",
            "DZD / g" to "DZD / g",
            "Buy" to "Achat",
            "Sell" to "Vente",
            "Official" to "Officiel",
            "Gap" to "Écart",
            "Favourites" to "Favoris",
            "All currencies" to "Toutes les devises",
            "Long-run series & daily table" to "Séries longues et tableau quotidien",
            "range change" to "variation période",
            "High" to "Haut",
            "Low" to "Bas",
            "Days" to "Jours",
            "Gold DZD/g" to "Or DZD/g",
            "Parallel mid" to "Marché parallèle",
            "Official BoA" to "BoA officielle",
            "drag to inspect" to "glisser pour inspecter",
            "Day" to "Jour",
            "DZD/g" to "DZD/g",
            "Source" to "Source",
            "No observations in this range" to "Aucune observation sur cette période",
            "Try a longer range or sync for fresh data" to "Essayez une période plus longue ou synchronisez",
            "7 days" to "7 jours",
            "30 days" to "30 jours",
            "90 days" to "90 jours",
            "180 days" to "180 jours",
            "1 year" to "1 an",
            "All" to "Tout",
            "Parallel, official & gold" to "Parallèle, officiel et or",
            "Currency" to "Devise",
            "Amount" to "Montant",
            "Gold weight (grams)" to "Poids d'or (grammes)",
            "Karat" to "Carat",
            "Sell to a changer" to "Vendre à un changeur",
            "buy rate" to "taux d'achat",
            "Buy from a changer" to "Acheter à un changeur",
            "at sell rate" to "au taux de vente",
            "Official Bank of Algeria" to "Banque d'Algérie officielle",
            "official rate" to "taux officiel",
            "Copy" to "Copier",
            "Share" to "Partager",
            "Reference value" to "Valeur de référence",
            "Reference price per gram. Jewellers and shops usually quote different buy-back prices." to "Prix de référence par gramme. Les bijoutiers et boutiques appliquent généralement d'autres prix de rachat.",
            "Sync from the Market tab to download rates and unlock conversions." to "Synchronisez depuis l'onglet Marché pour télécharger les taux et activer les conversions.",
            "No data yet" to "Aucune donnée",
            "Preparing your offline rates and conversions." to "Préparation des taux hors ligne et des conversions.",
            "Select currency" to "Choisir une devise",
            "Rates per 1 unit in Algerian dinars" to "Taux pour 1 unité en dinars algériens",
            "Waiting for data" to "En attente de données",
            "Loading rates…" to "Chargement des taux…",
            "no rate" to "aucun taux",
            "official rate not published" to "taux officiel non publié",
            "sync to refresh rates" to "synchronisez pour actualiser",
            "Daily moves & thresholds" to "Variations quotidiennes et seuils",
            "Daily move threshold" to "Seuil de variation quotidienne",
            "Flag a currency or gold when its daily move is at least this percent." to "Signaler une devise ou l'or lorsque sa variation quotidienne atteint au moins ce pourcentage.",
            "Save threshold" to "Enregistrer le seuil",
            "Currently triggered" to "Actuellement déclenchés",
            "quiet" to "calme",
            "All quiet" to "Tout est calme",
            "Absolute levels" to "Niveaux absolus",
            "alerts.json" to "Enregistré localement",
            "Saved locally" to "Enregistré localement",
            "Add level" to "Ajouter un niveau",
            "No absolute levels configured yet." to "Aucun niveau absolu configuré.",
            "Alerts are evaluated after every sync and highlighted on the Market tab. You can enable Android notifications in Settings." to "Les alertes sont évaluées après chaque synchronisation et mises en évidence dans l'onglet Marché. Activez les notifications Android dans Réglages.",
            "Enter a positive number" to "Saisissez un nombre positif",
            "above" to "au-dessus de",
            "below" to "en dessous de",
            "Appearance, alerts & data" to "Apparence, alertes et données",
            "Appearance" to "Apparence",
            "Theme" to "Thème",
            "System" to "Système",
            "Light" to "Clair",
            "Dark" to "Sombre",
            "Haptic feedback" to "Retour haptique",
            "Subtle vibration on taps and saves" to "Vibration légère lors des appuis et enregistrements",
            "Notifications" to "Notifications",
            "Local notification when a move triggers after sync" to "Notification locale lorsqu'une variation est déclenchée après synchronisation",
            "Send test notification" to "Envoyer une notification de test",
            "Uses Android local notifications only. No push servers or third-party services." to "Utilise uniquement les notifications locales Android. Aucun serveur push ni service tiers.",
            "Data & sync" to "Données et synchronisation",
            "Observations" to "Observations",
            "Since" to "Depuis",
            "Last data" to "Dernières données",
            "Share summary" to "Partager le résumé",
            "Export CSV" to "Exporter CSV",
            "Auto sync in background" to "Synchronisation automatique en arrière-plan",
            "Periodic refresh when the app is closed" to "Actualisation périodique lorsque l'application est fermée",
            "Interval" to "Intervalle",
            "6 hours" to "6 heures",
            "12 hours" to "12 heures",
            "24 hours" to "24 heures",
            "Language" to "Langue",
            "English" to "English",
            "Français" to "Français",
            "العربية" to "العربية",
            "Method" to "Méthode",
            "Privacy & openness" to "Confidentialité et transparence",
            "DZ Rate %s · Open source · Informational only" to "DZ Rate %s · Open source · Informations uniquement",
            "No observations to plot" to "Aucune observation à tracer",
            "Save" to "Enregistrer",
            "Cancel" to "Annuler",
            "Delete" to "Supprimer",
            "Add" to "Ajouter",
            "Edit level" to "Modifier le niveau",
            "Add level" to "Ajouter un niveau",
            "Asset" to "Actif",
            "Direction" to "Sens",
            "Value (DZD)" to "Valeur (DZD)",
            "Horizontal levels are saved locally in alerts.json; they trigger with other alerts." to "Les niveaux sont enregistrés localement dans alerts.json ; ils se déclenchent avec les autres alertes.",
            "Export complete" to "Export terminé",
            "Export failed" to "Échec de l'export",
            "Share CSV" to "Partager le CSV",
            "Save to device" to "Enregistrer sur l'appareil",
            "Copied CSV path" to "Chemin CSV copié",
            "No data to export" to "Aucune donnée à exporter",
            "Higher" to "Plus haut",
            "Lower" to "Plus bas",
            "Highest" to "Plus haut",
            "Lowest" to "Plus bas",
            "Buy/sell comparison" to "Comparaison achat/vente",
            "Spread" to "Écart",
            "Sell − buy" to "Vente − achat",
            "Official difference" to "Différence officielle",
            "All karats" to "Tous les carats",
            "Value for %s g" to "Valeur pour %s g",
            "Gold calculator" to "Calculateur d'or",
            "Weight & karat" to "Poids et carat",
            "DZD to grams" to "DZD en grammes",
            "Budget (DZD)" to "Budget (DZD)",
            "Grams you can buy" to "Grammes achetables",
            "Enter a weight or budget" to "Saisissez un poids ou un budget",
            "Quick presets" to "Raccourcis",
            "Favourite" to "Favori",
            "Remove favourite" to "Retirer des favoris",
            "Add favourite" to "Ajouter aux favoris",
            "Updated" to "Mis à jour",
            "No data" to "Aucune donnée",
            "Tap to open DZ Rate" to "Appuyez pour ouvrir DZ Rate",
            "Rate widget" to "Widget des taux",
            "Widget updates after sync and periodically in the background." to "Le widget se met à jour après synchronisation et périodiquement en arrière-plan.",
            "7D" to "7J",
            "30D" to "30J",
            "90D" to "90J",
            "180D" to "180J",
            "1Y" to "1A",
            "Data from %s · %s observations · informational only" to "Données du %s · %s observations · informations uniquement",
            "Seeded data from %s · %s observations · informational only" to "Données initiales du %s · %s observations · informations uniquement",
            "Synced · %d new observations" to "Synchronisé · %d nouvelles observations",
            "Synced · %d new observation" to "Synchronisé · %d nouvelle observation",
            "Sync failed — keeping saved data · %s" to "Échec de synchronisation — données conservées · %s",
            "Your saved data is untouched. %s" to "Vos données enregistrées sont intactes. %s",
            "Last data %s" to "Dernières données %s",
            "Loading %s…" to "Chargement de %s…",
            "No asset moved more than %s%% today" to "Aucun actif n'a varié de plus de %s%% aujourd'hui",
            "Saved · moves of %s%% or more" to "Enregistré · variations de %s%% ou plus",
            "Could not save: %s" to "Enregistrement impossible : %s",
            "%s · Parallel vs official" to "%s · Parallèle vs officiel",
            "%s · DZD per gram" to "%s · DZD par gramme",
            "1 %s = %s DZD" to "1 %s = %s DZD",
            "1 %s = %s DZD parallel mid" to "1 %s = %s DZD milieu parallèle",
            "No rate available for %s" to "Aucun taux pour %s",
            "Rates from %s · %s" to "Taux de %s · %s",
            " · parallel mid %.1f%% above official" to " · milieu parallèle %.1f%% au-dessus de l'officiel",
            "%dK gold" to "Or %dK",
            "%s g × %s DZD/g · %s · %s" to "%s g × %s DZD/g · %s · %s",
            "1 g = %s DZD reference" to "1 g = %s DZD référence",
            "No price available for %sK gold" to "Aucun prix pour l'or %sK",
            "1 %s = %s DZD" to "1 %s = %s DZD",
            "Sell to a changer: %s DZD" to "Vendre à un changeur : %s DZD",
            "Buy from a changer: %s DZD" to "Acheter à un changeur : %s DZD",
            "Official BoA: %s DZD" to "BoA officielle : %s DZD",
            "DZ Rate · %s" to "DZ Rate · %s",
            "Value: %s DZD (%s DZD/g)" to "Valeur : %s DZD (%s DZD/g)",
            "DZ Rate alerts · threshold %s%%" to "Alertes DZ Rate · seuil %s%%",
            "Triggered today:" to "Déclenchés aujourd'hui :",
            "No moves above the threshold today." to "Aucune variation au-dessus du seuil aujourd'hui.",
            "No observations in this range." to "Aucune observation sur cette période.",
            "Last %s%s (%s)" to "Dernier %s%s (%s)",
            "High %s · Low %s · %d days" to "Haut %s · Bas %s · %d jours",
            "From %s to %s" to "Du %s au %s",
            "Recent:" to "Récents :",
            "Missing history (real gaps, not interpolated): " to "Historique manquant (vrais trous, non interpolés) : ",
            "Parallel: %s" to "Parallèle : %s",
            "Official: %s" to "Officiel : %s",
            "Gold 24K" to "Or 24K",
            "Gold 21K" to "Or 21K",
            "Gold 18K" to "Or 18K",
            "DZ Rate conversion" to "Conversion DZ Rate",
            "pinned currencies" to "devises épinglées",
            "Euro" to "Euro",
            "US Dollar" to "Dollar américain",
            "British Pound" to "Livre sterling",
            "Canadian Dollar" to "Dollar canadien",
            "UAE Dirham" to "Dirham des Émirats",
            "Saudi Riyal" to "Riyal saoudien",
            "Tunisian Dinar" to "Dinar tunisien",
            "Turkish Lira" to "Livre turque",
            "EUR/DZD open dataset (MIT)" to "Jeu de données EUR/DZD (MIT)",
            "DZForex archive" to "Archive DZForex",
            "unknown error" to "erreur inconnue",
            "settings" to "Réglages",
            "arrow back" to "Retour",
            "share" to "Partager",
            "delete" to "Supprimer",
            "edit" to "Modifier",
            "DZ Rate · %s · %s" to "DZ Rate · %s · %s",
            "DZ Rate · no data synced yet" to "DZ Rate · aucune donnée synchronisée",
            "DZ Rate · no gold price available" to "DZ Rate · aucun prix de l'or disponible",
            "DZ Rate history" to "Historique DZ Rate",
            "DZ Rate alerts" to "Alertes DZ Rate",
            "DZ Rate market summary" to "Résumé du marché DZ Rate",
            "Square Port-Saïd parallel · Bank of Algeria official" to "Square Port-Saïd parallèle · Banque d'Algérie officielle",
            "Gold %dK: %s DZD/g (%s)" to "Or %dK : %s DZD/g (%s)",
            "%s: buy %s / sell %s · official %s · gap %s" to "%s : achat %s / vente %s · officiel %s · écart %s",
            "%s: %s to %s DZD (parallel)" to "%s : %s à %s DZD (parallèle)",
            "%s crossed above %s DZD (now %s)" to "%s a franchi %s DZD à la hausse (maintenant %s)",
            "%s crossed below %s DZD (now %s)" to "%s a franchi %s DZD à la baisse (maintenant %s)",
            "gold %dK: %s to %s DZD/g" to "or %dK : %s à %s DZD/g",
            "gold %dK crossed above %s DZD/g (now %s)" to "or %dK a franchi %s DZD/g à la hausse (maintenant %s)",
            "gold %dK crossed below %s DZD/g (now %s)" to "or %dK a franchi %s DZD/g à la baisse (maintenant %s)",
            "Missing %d days: %s → %s" to "%d jours manquants : %s → %s",
            "%d missing days in %d gaps · largest %s (%dd)" to "%d jours manquants dans %d trous · plus grand %s (%dj)",
            "For %s %s: +%s DZD spread between buy and sell" to "Pour %s %s : +%s DZD d'écart entre achat et vente",
            "%s above official" to "%s au-dessus de l'officiel",
            "At %dK reference price · %s DZD/g" to "Au prix de référence %dK · %s DZD/g",
            "parallel vs official" to "parallèle vs officiel",
            "EUR · Parallel" to "EUR · Parallèle",
            "%s · Parallel" to "%s · Parallèle",
            "BoA" to "BoA",
            "fetched %s" to "récupéré %s",
            "stale %dd" to "ancien %dj",
            "%d hours" to "%d heures",
            "%d active" to "%d actif(s)",
            "just now" to "à l'instant",
            "%d min ago" to "il y a %d min",
            "%d h ago" to "il y a %d h",
            "yesterday" to "hier",
            "%d days ago" to "il y a %d jours",
            "- %s: %s DZD/g" to "- %s : %s DZD/g",
            "- %s: buy %s / sell %s / official %s" to "- %s : achat %s / vente %s / officiel %s",
            "Widget updates after sync and periodically in the background. Long-press your home screen to add it." to "Le widget se met à jour après synchronisation et périodiquement en arrière-plan. Appui long sur l'écran d'accueil pour l'ajouter.",
            "Parallel %s" to "Parallèle %s",
            "Official %s" to "Officiel %s"
        ))

        put(AR, mapOfEntries(
            "Loading saved data…" to "جارٍ تحميل البيانات المحفوظة…",
            "Ready to sync — tap Sync to download rates and gold history" to "جاهز للمزامنة — اضغط Sync لتنزيل الأسعار وسجل الذهب",
            "Data" to "البيانات",
            "Seeded data" to "بيانات أولية",
            "Syncing — fetching EXDZ + coursdevise…" to "جارٍ المزامنة — تحميل EXDZ + coursdevise…",
            "Updating rates & history…" to "جارٍ تحديث الأسعار والسجل…",
            "Another sync is already running" to "هناك مزامنة أخرى قيد التشغيل",
            "Rates up to date" to "الأسعار محدّثة",
            "A sync is already running" to "المزامنة قيد التشغيل بالفعل",
            "Sync failed · kept saved data" to "فشلت المزامنة · تم الحفاظ على البيانات",
            "Copied to clipboard" to "تم النسخ إلى الحافظة",
            "Could not copy" to "تعذّر النسخ",
            "Rate alerts on" to "تم تشغيل تنبيهات الأسعار",
            "Rate alerts off" to "تم إيقاف تنبيهات الأسعار",
            "Notification permission denied" to "تم رفض إذن الإشعارات",
            "Test notification sent" to "تم إرسال إشعار تجريبي",
            "Could not send notification" to "تعذّر إرسال الإشعار",
            "Haptic feedback on" to "تم تشغيل الاستجابة اللمسية",
            "Haptic feedback off" to "تم إيقاف الاستجابة اللمسية",
            "Threshold saved" to "تم حفظ الحد",
            "Test notification — alerts will appear after sync." to "إشعار تجريبي — ستظهر التنبيهات بعد المزامنة.",
            "Rate alerts" to "تنبيهات الأسعار",
            "Local alerts when daily move thresholds trigger" to "تنبيهات محلية عند بلوغ حدود التغير اليومي",
            "Market" to "السوق",
            "History" to "السجل",
            "Converter" to "المحوّل",
            "Alerts" to "التنبيهات",
            "Settings" to "الإعدادات",
            "DZ Rate" to "DZ Rate",
            "Square Port-Saïd · Official BoA" to "ساحة بور سعيد · بنك الجزائر الرسمي",
            "Sync" to "مزامنة",
            "Syncing" to "جارٍ المزامنة",
            "Sync now" to "مزامنة الآن",
            "Loading saved rates…" to "جارٍ تحميل الأسعار المحفوظة…",
            "Opening your offline database. The screen is ready while data loads." to "جارٍ فتح قاعدة البيانات دون اتصال. الشاشة جاهزة أثناء التحميل.",
            "No rates yet" to "لا توجد أسعار بعد",
            "Download the latest Square Port-Saïd and Bank of Algeria rates, plus gold history. An internet connection is needed for the first sync." to "نزّل أحدث أسعار ساحة بور سعيد وبنك الجزائر مع سجل الذهب. يلزم اتصال بالإنترنت لأول مزامنة.",
            "Sync failed" to "فشلت المزامنة",
            "Retry" to "إعادة المحاولة",
            "Notable moves" to "تحركات ملحوظة",
            "Gold" to "الذهب",
            "DZD per gram" to "دج لكل غرام",
            "Currencies" to "العملات",
            "per 1 unit in DZD" to "لكل وحدة بالدينار",
            "Sources" to "المصادر",
            "last fetched" to "آخر تحديث",
            "No sources synced yet" to "لم تتم مزامنة أي مصدر بعد",
            "Informational only · Not financial advice" to "للمعلومات فقط · ليست نصيحة مالية",
            "Informational only · not financial advice" to "للمعلومات فقط · ليست نصيحة مالية",
            "DZD / g" to "دج / غ",
            "Buy" to "شراء",
            "Sell" to "بيع",
            "Official" to "رسمي",
            "Gap" to "الفارق",
            "Favourites" to "المفضلة",
            "All currencies" to "كل العملات",
            "Long-run series & daily table" to "سلاسل طويلة وجدول يومي",
            "range change" to "تغير الفترة",
            "High" to "أعلى",
            "Low" to "أدنى",
            "Days" to "الأيام",
            "Gold DZD/g" to "الذهب دج/غ",
            "Parallel mid" to "الموازي",
            "Official BoA" to "بنك الجزائر الرسمي",
            "drag to inspect" to "اسحب للاستعراض",
            "Day" to "اليوم",
            "DZD/g" to "دج/غ",
            "Source" to "المصدر",
            "No observations in this range" to "لا توجد بيانات في هذه الفترة",
            "Try a longer range or sync for fresh data" to "جرّب فترة أطول أو قم بالمزامنة",
            "7 days" to "7 أيام",
            "30 days" to "30 يومًا",
            "90 days" to "90 يومًا",
            "180 days" to "180 يومًا",
            "1 year" to "سنة",
            "All" to "الكل",
            "Parallel, official & gold" to "الموازي والرسمي والذهب",
            "Currency" to "العملة",
            "Amount" to "المبلغ",
            "Gold weight (grams)" to "وزن الذهب (غرام)",
            "Karat" to "العيار",
            "Sell to a changer" to "البيع لصراف",
            "buy rate" to "سعر الشراء",
            "Buy from a changer" to "الشراء من صراف",
            "at sell rate" to "سعر البيع",
            "Official Bank of Algeria" to "بنك الجزائر الرسمي",
            "official rate" to "السعر الرسمي",
            "Copy" to "نسخ",
            "Share" to "مشاركة",
            "Reference value" to "القيمة المرجعية",
            "Reference price per gram. Jewellers and shops usually quote different buy-back prices." to "سعر مرجعي للغرام. عادة ما تقدم محلات الصياغة أسعار شراء مختلفة.",
            "Sync from the Market tab to download rates and unlock conversions." to "قم بالمزامنة من تبويب السوق لتنزيل الأسعار وتفعيل التحويلات.",
            "No data yet" to "لا توجد بيانات بعد",
            "Preparing your offline rates and conversions." to "جارٍ تجهيز الأسعار والتحويلات دون اتصال.",
            "Select currency" to "اختر العملة",
            "Rates per 1 unit in Algerian dinars" to "الأسعار لكل وحدة بالدينار الجزائري",
            "Waiting for data" to "بانتظار البيانات",
            "Loading rates…" to "جارٍ تحميل الأسعار…",
            "no rate" to "لا يوجد سعر",
            "official rate not published" to "السعر الرسمي غير منشور",
            "sync to refresh rates" to "قم بالمزامنة لتحديث الأسعار",
            "Daily moves & thresholds" to "التحركات اليومية والحدود",
            "Daily move threshold" to "حد التغير اليومي",
            "Flag a currency or gold when its daily move is at least this percent." to "نبّه عند تغير عملة أو الذهب بهذا القدر اليومي على الأقل.",
            "Save threshold" to "حفظ الحد",
            "Currently triggered" to "المفعّلة حاليًا",
            "quiet" to "هادئ",
            "All quiet" to "كل شيء هادئ",
            "Absolute levels" to "المستويات المطلقة",
            "alerts.json" to "محفوظ محليًا",
            "Saved locally" to "محفوظ محليًا",
            "Add level" to "إضافة مستوى",
            "No absolute levels configured yet." to "لم تُضبط مستويات مطلقة بعد.",
            "Alerts are evaluated after every sync and highlighted on the Market tab. You can enable Android notifications in Settings." to "تُقيَّم التنبيهات بعد كل مزامنة وتظهر في تبويب السوق. يمكنك تشغيل إشعارات أندرويد من الإعدادات.",
            "Enter a positive number" to "أدخل رقمًا موجبًا",
            "above" to "فوق",
            "below" to "تحت",
            "Appearance, alerts & data" to "المظهر والتنبيهات والبيانات",
            "Appearance" to "المظهر",
            "Theme" to "السمة",
            "System" to "النظام",
            "Light" to "فاتح",
            "Dark" to "داكن",
            "Haptic feedback" to "الاستجابة اللمسية",
            "Subtle vibration on taps and saves" to "اهتزاز خفيف عند اللمس والحفظ",
            "Notifications" to "الإشعارات",
            "Local notification when a move triggers after sync" to "إشعار محلي عند تحقق التغير بعد المزامنة",
            "Send test notification" to "إرسال إشعار تجريبي",
            "Uses Android local notifications only. No push servers or third-party services." to "يستخدم إشعارات أندرويد المحلية فقط. لا خوادم دفع ولا خدمات خارجية.",
            "Data & sync" to "البيانات والمزامنة",
            "Observations" to "الملاحظات",
            "Since" to "منذ",
            "Last data" to "آخر بيانات",
            "Share summary" to "مشاركة الملخص",
            "Export CSV" to "تصدير CSV",
            "Auto sync in background" to "مزامنة تلقائية في الخلفية",
            "Periodic refresh when the app is closed" to "تحديث دوري عند إغلاق التطبيق",
            "Interval" to "الفترة",
            "6 hours" to "6 ساعات",
            "12 hours" to "12 ساعة",
            "24 hours" to "24 ساعة",
            "Language" to "اللغة",
            "English" to "English",
            "Français" to "Français",
            "العربية" to "العربية",
            "Method" to "الطريقة",
            "Privacy & openness" to "الخصوصية والشفافية",
            "DZ Rate %s · Open source · Informational only" to "DZ Rate %s · مفتوح المصدر · للمعلومات فقط",
            "No observations to plot" to "لا توجد بيانات للرسم",
            "Save" to "حفظ",
            "Cancel" to "إلغاء",
            "Delete" to "حذف",
            "Add" to "إضافة",
            "Edit level" to "تعديل المستوى",
            "Asset" to "الأصل",
            "Direction" to "الاتجاه",
            "Value (DZD)" to "القيمة (دج)",
            "Horizontal levels are saved locally in alerts.json; they trigger with other alerts." to "تُحفظ المستويات محليًا في alerts.json وتعمل مع بقية التنبيهات.",
            "Export complete" to "اكتمل التصدير",
            "Export failed" to "فشل التصدير",
            "Share CSV" to "مشاركة CSV",
            "Save to device" to "حفظ على الجهاز",
            "Copied CSV path" to "تم نسخ مسار CSV",
            "No data to export" to "لا توجد بيانات للتصدير",
            "Higher" to "أعلى",
            "Lower" to "أدنى",
            "Highest" to "الأعلى",
            "Lowest" to "الأدنى",
            "Buy/sell comparison" to "مقارنة الشراء والبيع",
            "Spread" to "الفارق",
            "Sell − buy" to "بيع − شراء",
            "Official difference" to "الفرق عن الرسمي",
            "All karats" to "كل العيارات",
            "Value for %s g" to "القيمة لـ %s غ",
            "Gold calculator" to "حاسبة الذهب",
            "Weight & karat" to "الوزن والعيار",
            "DZD to grams" to "من الدينار إلى الغرام",
            "Budget (DZD)" to "الميزانية (دج)",
            "Grams you can buy" to "الغرامات الممكن شراؤها",
            "Enter a weight or budget" to "أدخل وزنًا أو ميزانية",
            "Quick presets" to "قيم سريعة",
            "Favourite" to "مفضلة",
            "Remove favourite" to "إزالة من المفضلة",
            "Add favourite" to "إضافة إلى المفضلة",
            "Updated" to "محدّث",
            "No data" to "لا بيانات",
            "Tap to open DZ Rate" to "اضغط لفتح DZ Rate",
            "Rate widget" to "ودجت الأسعار",
            "Widget updates after sync and periodically in the background." to "يتحدث الودجت بعد المزامنة ودوريًا في الخلفية.",
            "Data from %s · %s observations · informational only" to "بيانات من %s · %s ملاحظة · للمعلومات فقط",
            "Seeded data from %s · %s observations · informational only" to "بيانات أولية من %s · %s ملاحظة · للمعلومات فقط",
            "Synced · %d new observations" to "تمت المزامنة · %d ملاحظة جديدة",
            "Synced · %d new observation" to "تمت المزامنة · %d ملاحظة جديدة",
            "Sync failed — keeping saved data · %s" to "فشلت المزامنة — الاحتفاظ بالبيانات · %s",
            "Your saved data is untouched. %s" to "بياناتك المحفوظة سليمة. %s",
            "Last data %s" to "آخر بيانات %s",
            "Loading %s…" to "جارٍ تحميل %s…",
            "No asset moved more than %s%% today" to "لم يتحرك أي أصل أكثر من %s%% اليوم",
            "Saved · moves of %s%% or more" to "تم الحفظ · التغيرات من %s%% فأكثر",
            "Could not save: %s" to "تعذّر الحفظ: %s",
            "%s · Parallel vs official" to "%s · الموازي مقابل الرسمي",
            "%s · DZD per gram" to "%s · دج لكل غرام",
            "1 %s = %s DZD" to "1 %s = %s دج",
            "1 %s = %s DZD parallel mid" to "1 %s = %s دج موازي",
            "No rate available for %s" to "لا يوجد سعر لـ %s",
            "Rates from %s · %s" to "الأسعار من %s · %s",
            " · parallel mid %.1f%% above official" to " · الموازي أعلى من الرسمي بـ %.1f%%",
            "%dK gold" to "ذهب %dK",
            "%s g × %s DZD/g · %s · %s" to "%s غ × %s دج/غ · %s · %s",
            "1 g = %s DZD reference" to "1 غ = %s دج مرجعي",
            "No price available for %sK gold" to "لا يوجد سعر لذهب %sK",
            "1 %s = %s DZD" to "1 %s = %s دج",
            "Sell to a changer: %s DZD" to "البيع لصراف: %s دج",
            "Buy from a changer: %s DZD" to "الشراء من صراف: %s دج",
            "Official BoA: %s DZD" to "بنك الجزائر الرسمي: %s دج",
            "DZ Rate · %s" to "DZ Rate · %s",
            "Value: %s DZD (%s DZD/g)" to "القيمة: %s دج (%s دج/غ)",
            "DZ Rate alerts · threshold %s%%" to "تنبيهات DZ Rate · الحد %s%%",
            "Triggered today:" to "المفعّلة اليوم:",
            "No moves above the threshold today." to "لا توجد تحركات فوق الحد اليوم.",
            "No observations in this range." to "لا توجد ملاحظات في هذه الفترة.",
            "Last %s%s (%s)" to "الأخير %s%s (%s)",
            "High %s · Low %s · %d days" to "أعلى %s · أدنى %s · %d يوم",
            "From %s to %s" to "من %s إلى %s",
            "Recent:" to "الأخيرة:",
            "Missing history (real gaps, not interpolated): " to "سجل ناقص (فجوات حقيقية دون استقراء): ",
            "Parallel: %s" to "الموازي: %s",
            "Official: %s" to "الرسمي: %s",
            "7D" to "7ي",
            "30D" to "30ي",
            "90D" to "90ي",
            "180D" to "180ي",
            "1Y" to "سنة",
            "Gold 24K" to "ذهب 24K",
            "Gold 21K" to "ذهب 21K",
            "Gold 18K" to "ذهب 18K",
            "DZ Rate conversion" to "تحويل DZ Rate",
            "pinned currencies" to "العملات المثبتة",
            "Euro" to "يورو",
            "US Dollar" to "دولار أمريكي",
            "British Pound" to "جنيه إسترليني",
            "Canadian Dollar" to "دولار كندي",
            "UAE Dirham" to "درهم إماراتي",
            "Saudi Riyal" to "ريال سعودي",
            "Tunisian Dinar" to "دينار تونسي",
            "Turkish Lira" to "ليرة تركية",
            "EUR/DZD open dataset (MIT)" to "مجموعة بيانات EUR/DZD (MIT)",
            "DZForex archive" to "أرشيف DZForex",
            "unknown error" to "خطأ غير معروف",
            "settings" to "الإعدادات",
            "arrow back" to "رجوع",
            "share" to "مشاركة",
            "delete" to "حذف",
            "edit" to "تعديل",
            "DZ Rate · %s · %s" to "DZ Rate · %s · %s",
            "DZ Rate · no data synced yet" to "DZ Rate · لا بيانات متزامنة بعد",
            "DZ Rate · no gold price available" to "DZ Rate · لا يوجد سعر للذهب",
            "DZ Rate history" to "سجل DZ Rate",
            "DZ Rate alerts" to "تنبيهات DZ Rate",
            "DZ Rate market summary" to "ملخص سوق DZ Rate",
            "Square Port-Saïd parallel · Bank of Algeria official" to "ساحة بور سعيد الموازية · بنك الجزائر الرسمي",
            "Gold %dK: %s DZD/g (%s)" to "ذهب %dK: %s دج/غ (%s)",
            "%s: buy %s / sell %s · official %s · gap %s" to "%s: شراء %s / بيع %s · رسمي %s · فارق %s",
            "%s: %s to %s DZD (parallel)" to "%s: %s إلى %s دج (موازي)",
            "%s crossed above %s DZD (now %s)" to "%s تجاوز %s دج صعودًا (الآن %s)",
            "%s crossed below %s DZD (now %s)" to "%s تجاوز %s دج هبوطًا (الآن %s)",
            "gold %dK: %s to %s DZD/g" to "ذهب %dK: %s إلى %s دج/غ",
            "gold %dK crossed above %s DZD/g (now %s)" to "ذهب %dK تجاوز %s دج/غ صعودًا (الآن %s)",
            "gold %dK crossed below %s DZD/g (now %s)" to "ذهب %dK تجاوز %s دج/غ هبوطًا (الآن %s)",
            "Missing %d days: %s → %s" to "%d أيام ناقصة: %s → %s",
            "%d missing days in %d gaps · largest %s (%dd)" to "%d أيام ناقصة في %d فجوات · الأكبر %s (%d ي)",
            "For %s %s: +%s DZD spread between buy and sell" to "لـ %s %s: +%s دج فارق بين الشراء والبيع",
            "%s above official" to "%s أعلى من الرسمي",
            "At %dK reference price · %s DZD/g" to "بسعر مرجعي %dK · %s دج/غ",
            "parallel vs official" to "الموازي مقابل الرسمي",
            "EUR · Parallel" to "EUR · الموازي",
            "%s · Parallel" to "%s · الموازي",
            "BoA" to "ب.ج",
            "fetched %s" to "جُلب %s",
            "stale %dd" to "قديم %d ي",
            "%d hours" to "%d ساعات",
            "%d active" to "%d نشط",
            "just now" to "الآن",
            "%d min ago" to "قبل %d دقيقة",
            "%d h ago" to "قبل %d ساعة",
            "yesterday" to "أمس",
            "%d days ago" to "قبل %d أيام",
            "- %s: %s DZD/g" to "- %s: %s دج/غ",
            "- %s: buy %s / sell %s / official %s" to "- %s: شراء %s / بيع %s / رسمي %s",
            "Widget updates after sync and periodically in the background. Long-press your home screen to add it." to "يتحدث الودجت بعد المزامنة ودوريًا في الخلفية. اضغط مطولًا على الشاشة الرئيسية لإضافته.",
            "Parallel %s" to "الموازي %s",
            "Official %s" to "الرسمي %s"
        ))
    }

    // World currencies / derived official-equivalent labels added later.
    private val EXTRA_TRANSLATIONS: Map<String, Map<String, String>> = mapOf(
        FR to mapOf(
            "World currencies" to "Devises mondiales",
            "World currencies…" to "Devises mondiales…",
            "World currencies · %s" to "Devises mondiales · %s",
            "%d · derived cross-rates" to "%d · taux croisés dérivés",
            "Derived from BoA official USD/DZD × CC0 currency-api USD cross-rates. Not directly published by the Bank of Algeria." to
                "Dérivé du USD/DZD officiel BoA × taux croisés USD de la CC0 currency-api. Non publié directement par la Banque d'Algérie.",
            "Show fewer" to "Afficher moins",
            "Show all %d" to "Afficher les %d",
            "Derived" to "Dérivé",
            "Derived cross" to "Croisé dérivé",
            "Derived cross-rate" to "Taux croisé dérivé",
            "Derived world cross-rate" to "Taux croisé mondial dérivé",
            "Derived cross-rate (not BoA)" to "Taux croisé dérivé (pas BoA)",
            "Derived official-equivalent cross-rates · not Bank of Algeria publications" to
                "Taux croisés équivalents officiels dérivés · pas des publications de la Banque d'Algérie",
            "Derived from BoA official USD/DZD × CC0 currency-api · %s" to
                "Dérivé du USD/DZD officiel BoA × CC0 currency-api · %s",
            "Derived world cross-rate · not published by the Bank of Algeria" to
                "Taux croisé mondial dérivé · non publié par la Banque d'Algérie",
            "Derived cross-rate: %s DZD" to "Taux croisé dérivé : %s DZD",
            "1 %s = %s DZD · derived, not BoA-published" to "1 %s = %s DZD · dérivé, non publié par la BoA",
            "1 %s = %s DZD derived official-equivalent" to "1 %s = %s DZD équivalent officiel dérivé",
            "derived rate" to "taux dérivé",
            "official-equivalent derived from BoA USD" to "équivalent officiel dérivé du USD BoA",
            "parallel vs derived cross-rate" to "parallèle vs taux croisé dérivé",
            "%s · Derived cross-rate" to "%s · Taux croisé dérivé",
            "%s · Parallel vs derived cross-rate" to "%s · Parallèle vs taux croisé dérivé",
            "Derived: %s" to "Dérivé : %s",
            "Derived %s" to "Dérivé %s",
            "%s: derived %s DZD (not BoA-published)" to "%s : dérivé %s DZD (non publié par la BoA)",
            "Plus %d world currencies as derived official-equivalent cross-rates (not BoA-published)" to
                "Plus %d devises mondiales en taux croisés équivalents officiels dérivés (non publiés par la BoA)",
            "All world currencies · rates per 1 unit in DZD" to "Toutes les devises mondiales · taux pour 1 unité en DZD",
            "Derived official-equivalent cross-rates · not Bank of Algeria publications" to
                "Taux croisés équivalents officiels dérivés · pas des publications de la Banque d'Algérie",
            "Notifications are blocked — enable them in system settings" to
                "Les notifications sont bloquées — activez-les dans les paramètres système",
            "Notifications are blocked" to "Notifications bloquées",
            "Enable them in system settings to receive rate alerts." to
                "Activez-les dans les paramètres système pour recevoir les alertes de taux.",
            "Open settings" to "Ouvrir les paramètres",
            "Back" to "Retour",
            "Crypto & cards" to "Crypto et cartes",
            "Official rate from %s · %s" to "Taux officiel de %s · %s",
            "Official rate only · parallel not published" to
                "Taux officiel uniquement · parallèle non publié",
            "1 %s = %s DZD official only" to "1 %s = %s DZD officiel uniquement",
            "parallel rate not published" to "taux parallèle non publié",
            "not published by the Bank of Algeria" to "non publié par la Banque d'Algérie",
            "Some sources are degraded" to "Certaines sources sont dégradées",
            "Price chart · %d points" to "Graphique des prix · %d points",
            "degraded · %d failed" to "dégradée · %d échec(s)",
            "%d failed" to "%d échec(s)",
            "Last success %s" to "Dernier succès %s",
            "No recent success" to "Aucun succès récent",
            "%s: %s to %s DZD%s" to "%s : %s à %s DZD%s",
            "%s · Official BoA" to "%s · BoA officiel",
            "Derived from BoA official USD/DZD × CC0 currency-api USD cross-rates. " to
                "Dérivé du taux officiel USD/DZD de la BoA × taux croisés USD currency-api (CC0). "
        ),
        AR to mapOf(
            "World currencies" to "العملات العالمية",
            "World currencies…" to "العملات العالمية…",
            "World currencies · %s" to "العملات العالمية · %s",
            "%d · derived cross-rates" to "%d · أسعار تقاطع مشتقة",
            "Derived from BoA official USD/DZD × CC0 currency-api USD cross-rates. Not directly published by the Bank of Algeria." to
                "مشتق من USD/DZD الرسمي لبنك الجزائر × أسعار تقاطع USD من CC0 currency-api. غير منشور مباشرة من بنك الجزائر.",
            "Show fewer" to "عرض أقل",
            "Show all %d" to "عرض الكل %d",
            "Derived" to "مشتق",
            "Derived cross" to "تقاطع مشتق",
            "Derived cross-rate" to "سعر تقاطع مشتق",
            "Derived world cross-rate" to "سعر تقاطع عالمي مشتق",
            "Derived cross-rate (not BoA)" to "سعر تقاطع مشتق (ليس بنك الجزائر)",
            "Derived official-equivalent cross-rates · not Bank of Algeria publications" to
                "أسعار تقاطع مكافئة رسمية مشتقة · ليست منشورات بنك الجزائر",
            "Derived from BoA official USD/DZD × CC0 currency-api · %s" to
                "مشتق من USD/DZD الرسمي لبنك الجزائر × CC0 currency-api · %s",
            "Derived world cross-rate · not published by the Bank of Algeria" to
                "سعر تقاطع عالمي مشتق · غير منشور من بنك الجزائر",
            "Derived cross-rate: %s DZD" to "سعر تقاطع مشتق: %s دج",
            "1 %s = %s DZD · derived, not BoA-published" to "1 %s = %s دج · مشتق، غير منشور من بنك الجزائر",
            "1 %s = %s DZD derived official-equivalent" to "1 %s = %s دج مكافئ رسمي مشتق",
            "derived rate" to "سعر مشتق",
            "official-equivalent derived from BoA USD" to "مكافئ رسمي مشتق من USD بنك الجزائر",
            "parallel vs derived cross-rate" to "الموازي مقابل سعر تقاطع مشتق",
            "%s · Derived cross-rate" to "%s · سعر تقاطع مشتق",
            "%s · Parallel vs derived cross-rate" to "%s · الموازي مقابل سعر تقاطع مشتق",
            "Derived: %s" to "مشتق: %s",
            "Derived %s" to "مشتق %s",
            "%s: derived %s DZD (not BoA-published)" to "%s: مشتق %s دج (غير منشور من بنك الجزائر)",
            "Plus %d world currencies as derived official-equivalent cross-rates (not BoA-published)" to
                "إضافة %d عملة عالمية كأسعار تقاطع مكافئة رسمية مشتقة (غير منشورة من بنك الجزائر)",
            "All world currencies · rates per 1 unit in DZD" to "كل العملات العالمية · الأسعار لكل وحدة بالدينار",
            "Derived official-equivalent cross-rates · not Bank of Algeria publications" to
                "أسعار تقاطع مكافئة رسمية مشتقة · ليست منشورات بنك الجزائر",
            "Notifications are blocked — enable them in system settings" to
                "الإشعارات محظورة — فعّلها من إعدادات النظام",
            "Notifications are blocked" to "الإشعارات محظورة",
            "Enable them in system settings to receive rate alerts." to
                "فعّلها من إعدادات النظام لتلقّي تنبيهات الأسعار.",
            "Open settings" to "فتح الإعدادات",
            "Back" to "رجوع",
            "Crypto & cards" to "العملات الرقمية والبطاقات",
            "Official rate from %s · %s" to "السعر الرسمي من %s · %s",
            "Official rate only · parallel not published" to
                "السعر الرسمي فقط · الموازي غير منشور",
            "1 %s = %s DZD official only" to "1 %s = %s دج رسمي فقط",
            "parallel rate not published" to "السعر الموازي غير منشور",
            "not published by the Bank of Algeria" to "غير منشور من بنك الجزائر",
            "Some sources are degraded" to "بعض المصادر متدهورة",
            "Price chart · %d points" to "مخطط الأسعار · %d نقاط",
            "degraded · %d failed" to "متدهور · %d فشل",
            "%d failed" to "%d فشل",
            "Last success %s" to "آخر نجاح %s",
            "No recent success" to "لا نجاح حديث",
            "%s: %s to %s DZD%s" to "%s: %s إلى %s دج%s",
            "%s · Official BoA" to "%s · بنك الجزائر الرسمي",
            "Derived from BoA official USD/DZD × CC0 currency-api USD cross-rates. " to
                "مشتق من سعر الصرف الرسمي USD/DZD لبنك الجزائر × أسعار التقاطع USD من currency-api (CC0). "
        )
    )

    private fun mapOfEntries(vararg pairs: Pair<String, String>): Map<String, String> =
        pairs.toMap()

    /** All short UI keys available for [lang] (used by localization completeness tests). */
    fun translationKeys(lang: String): Set<String> {
        val code = normalize(lang)
        return (TRANSLATIONS[code]?.keys ?: emptySet()) +
            (EXTRA_TRANSLATIONS[code]?.keys ?: emptySet())
    }

    /** All long-form document keys (`method`, `privacy`, `license`) for [lang]. */
    fun longTextKeys(lang: String): Set<String> {
        val code = normalize(lang)
        return if (code == EN) LONG_EN.keys else LONG_TR[code]?.keys ?: emptySet()
    }

    /** Raw translated template; falls back to the English key when missing. */
    fun template(key: String, lang: String): String {
        val code = normalize(lang)
        if (code == EN) return key
        return TRANSLATIONS[code]?.get(key) ?: EXTRA_TRANSLATIONS[code]?.get(key) ?: key
    }
}
