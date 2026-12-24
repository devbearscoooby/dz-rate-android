/* =====================================================================
   coursdevise.com : DONNÉES DU JOUR (le seul fichier à modifier chaque jour)

   - releve   : date et heure du relevé (heure d'Alger, +01:00)
   - devises  : achat = prix payé par le cambiste, vente = prix demandé,
                hier = cours d'achat de la veille (sert à calculer la variation),
                officiel = cours de la Banque d'Algérie (null si inconnu : affiché « — »)
   - or       : prix = prix du gramme en dinars sur le marché, par carat (24, 21, 18),
                historique = prix des derniers jours, du plus ancien au plus récent
                (ajouter la ligne du jour à la fin, supprimer la plus ancienne)

   Garder le format JSON entre les accolades : guillemets doubles, pas de
   virgule après le dernier élément, pas de commentaire à l'intérieur.
   ===================================================================== */
window.CD_DATA = {
  "releve": "2026-11-26T12:00:00+01:00",
  "devises": [
    { "code": "EUR", "achat": 276, "vente": 278, "hier": 274, "officiel": 150.08 },
    { "code": "USD", "achat": 252, "vente": 257, "hier": 236, "officiel": 137.25 },
    { "code": "GBP", "achat": 317, "vente": 319, "hier": 307, "officiel": 179.50 },
    { "code": "CAD", "achat": 175, "vente": 176, "hier": 167, "officiel": 96.20 },
    { "code": "CHF", "achat": 285, "vente": 287, "hier": 285, "officiel": null },
    { "code": "TRY", "achat": 5.50, "vente": 6, "hier": 5.50, "officiel": null },
    { "code": "SAR", "achat": 62, "vente": 67, "hier": 60, "officiel": 36.30 },
    { "code": "AED", "achat": 62, "vente": 67, "hier": 61, "officiel": 37.06 },
    { "code": "CNY", "achat": 32, "vente": 34, "hier": 32, "officiel": null },
    { "code": "TND", "achat": 78, "vente": 80, "hier": 78, "officiel": null },
    { "code": "MAD", "achat": 21, "vente": 23, "hier": 21, "officiel": null }
  ],
  "or": {
    "releve": "2026-11-07T19:30:00+01:00",
    "prix": { "24": 28220, "21": 24690, "18": 21150 },
    "historique": [
      { "date": "2026-10-25", "24": 30840, "21": 26990, "18": 21130 },
      { "date": "2026-10-26", "24": 31070, "21": 27190, "18": 23300 },
      { "date": "2026-10-27", "24": 31400, "21": 27480, "18": 23550 },
      { "date": "2026-10-28", "24": 31180, "21": 27280, "18": 23390 },
      { "date": "2026-10-29", "24": 31020, "21": 27140, "18": 23270 },
      { "date": "2026-10-30", "24": 30000, "21": 26250, "18": 22500 },
      { "date": "2026-10-31", "24": 30040, "21": 26290, "18": 22530 },
      { "date": "2026-11-01", "24": 29960, "21": 26220, "18": 22470 },
      { "date": "2026-11-02", "24": 30500, "21": 26690, "18": 22880 },
      { "date": "2026-11-03", "24": 30360, "21": 26570, "18": 22770 },
      { "date": "2026-11-04", "24": 31430, "21": 27500, "18": 23570 },
      { "date": "2026-11-05", "24": 31740, "21": 27770, "18": 23810 },
      { "date": "2026-11-06", "24": 31440, "21": 27510, "18": 23580 },
      { "date": "2026-11-07", "24": 31490, "21": 27550, "18": 23620 }
    ]
  }
};
