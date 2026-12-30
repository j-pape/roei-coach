// Alle zichtbare teksten van de website, centraal, in het Nederlands.
// Engels komt later: maak i18n/en.ts met dezelfde vorm (`satisfies Strings`) en registreer het in i18n/index.ts.
// Pagina's bevatten geen vaste tekst; alleen sleutels uit dit bestand.

export const nl = {
  site: {
    name: 'Roei-coach',
    tagline: 'Technieksanalyse voor roeicoaches, gratis op je telefoon',
    skip: 'Direct naar de inhoud',
    navLabel: 'Hoofdmenu',
    nav: { home: 'Home', analyse: 'Analyseer een video', video: "Video's", roeihaal: 'Roeihaal', roeihaalBoat: 'Haal per boottype', roeihaalStart: 'De start', shots: 'Schermafbeeldingen', help: 'Hulp', privacy: 'Privacy' },
    footerLine: 'Roei-coach is gratis, zonder account en zonder advertenties. De analyse gebeurt op je eigen telefoon of, op de pagina Analyseer een video, in je eigen browser.',
    footerPrivacy: 'Privacyverklaring',
    footerHelp: 'Hulp en handleiding',
    footerAnalyse: 'Analyseer een video',
    newTabNote: 'De links openen in een nieuw tabblad.',
    notFoundTitle: 'Pagina niet gevonden',
    notFoundText: 'Deze pagina bestaat niet (meer).',
    notFoundBack: 'Terug naar de startpagina'
  },
  playStore: {
    soon: 'Binnenkort in de Play Store',
    soonNote: 'De app staat nog niet in de Google Play Store. Zodra dat zo is, vind je hier de link.',
    available: 'Download in de Google Play Store'
  },
  home: {
    donate: {
      title: 'Bijdragen',
      text: "Deze app is gratis en zonder advertenties. Wil je bijdragen aan de kosten? Dat is vrijwillig en gaat naar Jos Pape persoonlijk, geen goed doel. Je krijgt er niets extra's voor.",
      button: 'Doneer via PayPal'
    },
    seoTitle: 'Roei-coach: roeitechniek analyseren met je telefoon',
    seoDescription:
      'Gratis Android-app voor roeicoaches: skelet, slagfrequentie, snelheid en bewegingsvolgorde (benen, rug, armen) uit video. Geen account, geen advertenties, de analyse draait op je telefoon.',
    heroTitle: 'Zie wat een roeier doet, op je telefoon',
    heroLead:
      'Roei-coach laat met de camera van je telefoon het skelet van de roeier zien, telt de slagfrequentie en toont of de roeier de haal goed opbouwt: eerst benen, dan rug, dan armen. Gemaakt voor roeicoaches op clubniveau.',
    heroAlt: 'Startscherm van de app met de drie keuzes Live, Galerij en Analyse',
    freeTitle: 'Gratis, zonder gedoe',
    freeItems: [
      { title: 'Gratis', text: 'Geen betaalde versie, geen abonnement.' },
      { title: 'Geen account', text: 'Je hoeft je nergens aan te melden. Installeren en beginnen.' },
      { title: 'Geen advertenties', text: 'En de app houdt geen statistieken bij over wat je doet.' },
      { title: 'Analyse op je toestel', text: 'Video, skelet en cijfers blijven op je telefoon. Ze gaan alleen weg als jij ze deelt.' }
    ],
    forTitle: 'Voor wie',
    forText:
      'Voor de coach langs de kant, in de coachboot of op de fiets, bij een skiff of een ploeg. Je filmt een paar minuten, tikt op de roeier en krijgt cijfers en beelden voor het nagesprek. Het is een hulpmiddel voor de coach, geen vervanging van zijn oog.',
    modesTitle: 'Drie manieren om te werken',
    modes: [
      {
        id: 'live',
        name: 'Live',
        lead: 'Tijdens de training, met de camera.',
        items: [
          'Skelet op de roeier, in beeld terwijl hij roeit',
          'Slagfrequentie (SPM) live',
          'Snelheid en splittijd per 500 m via gps',
          'Opnemen met één knop, voor later terugkijken'
        ]
      },
      {
        id: 'opname',
        name: 'Opname analyseren',
        lead: 'Achteraf, met een video uit je galerij.',
        items: [
          'Kies een video uit de galerij, tik op de roeier en laat de app het werk doen',
          'Volgcamera: het beeld blijft op de roeier, ook als de boot door beeld vaart',
          'Sporen van hand en rug: zie waar het handvat en de rug heen gaan',
          'Deel de analysevideo direct via WhatsApp'
        ]
      },
      {
        id: 'analyse',
        name: 'Analyse',
        lead: 'Voor het nagesprek, met cijfers per haal.',
        items: [
          'O-diagram: de snelheid van handvat, benen, rug en armen door de haal heen',
          'Web: tien kentallen als percentage van een referentie',
          'Kentallen, ook plaatsingstijd en uitdraaitijd van het handvat',
          'Volgorde benen, rug, armen: klopt die per haal?',
          'PDF-rapport met een bronnenbijlage, om te delen met de roeier',
          'Ploeganalyse: alle roeiers samen, met de slag als referentie'
        ]
      }
    ],
    reliabilityTitle: 'Hoe betrouwbaar zijn de cijfers?',
    reliabilityIntro: 'Eerlijk antwoord: goed genoeg voor een coachgesprek, niet goed genoeg om als meetinstrument te gebruiken.',
    reliabilityPoints: [
      {
        title: 'Een schatting uit video',
        text: 'De cijfers komen uit beeld van een gewone telefooncamera. Hoeken en snelheden zijn een schatting. De foutmarge in de app is zelf ook een aanname (ruis van 2 pixels per punt), niet gemeten tegen een referentie.'
      },
      {
        title: 'Controles op geloofwaardigheid',
        text: 'Elke haal wordt gecontroleerd: is het ritme plausibel, is de bewegingsvolgorde logisch, is het handvatspoor geldig? Halen die niet door de controles komen, tellen niet mee in het gemiddelde en staan als onzeker aangemerkt.'
      },
      {
        title: 'Het teken ≈',
        text: 'Een kental met ≈ ervoor is indicatief: het hangt sterk af van het moment van catch en finish of van de piekkeuze. Gebruik het als richting, niet als exacte waarde.'
      },
      {
        title: 'Lichaam en handvat, geen blad',
        text: 'Roei-coach meet de timing van het lichaam en het handvat, niet van het blad. Of het blad echt in het water staat, zie je niet in de cijfers. Plaatsingstijd en uitdraaitijd zijn dus handvattijden, geen bladmeting.'
      }
    ],
    ctaTitle: 'Binnenkort te installeren',
    ctaText: 'De app is gratis en komt in de Google Play Store. Android alleen; een iPhone-versie is er niet.',
    ctaLinks: { analyse: 'Analyseer een video in je browser', shots: 'Bekijk de schermafbeeldingen', video: "Bekijk de video's", help: 'Lees hoe je het beste filmt' },
    webAnalyseTitle: 'Ook in je browser',
    webAnalyseText: 'Geen Android-telefoon bij de hand? Op de pagina "Analyseer een video" kies je een opname van je computer en krijg je dezelfde analyse. De video blijft op je eigen computer; er wordt niets geüpload.',
    webAnalyseButton: 'Analyseer een video',
    videoTitle: 'Zie het in 48 seconden',
    videoText: 'Een korte video laat zien wat Roei-coach doet: van opname tot skelet, krachtbron en O-diagram.',
    videoAlt: 'Beeld uit de video "Roei-coach in het kort"',
    videoLink: "Bekijk de video's"
  },
  video: {
    seoTitle: "Video's over Roei-coach",
    seoDescription: "Vier korte uitlegvideo's met Nederlandse ondertitels: Roei-coach in het kort, een opname analyseren, het O-diagram lezen en hoe de app rekent.",
    title: "Video's",
    lead: "Vier korte uitlegvideo's over Roei-coach, van een overzicht in minder dan een minuut tot een kijkje onder de motorkap. De video's staan op deze website zelf: er wordt niets van buiten geladen en er is geen tracking. Ze starten pas als je op afspelen drukt.",
    duration: 'Duur',
    captionsHint: 'Ondertitels (Nederlands) zet je aan met de CC-knop in de speler.',
    captionsDownload: 'Ondertitels downloaden (.srt)',
    captionsTrack: 'Nederlands',
    fallback: 'Je browser kan deze video niet afspelen.',
    items: {
      'roei-coach-in-het-kort': { title: 'Roei-coach in het kort', duration: '0:48', text: 'In minder dan een minuut: wat de gratis Android-app doet, van filmen en aantikken tot skelet, krachtbron en O-diagram, ook op de ergometer.' },
      'opname-analyseren': { title: 'Een opname analyseren, stap voor stap', duration: '2:43', text: 'Een opname kiezen, de roeier aantikken, de speler met skelet en spoor, de krachtbron, de kerngetallen, de volgorde in de haal en het pdf-rapport.' },
      'o-diagram-lezen': { title: 'Het O-diagram lezen', duration: '1:50', text: 'De assen, hoe de lus ontstaat, wat de kleuren betekenen, welke volgorde je verwacht en hoe je een ploeg vergelijkt. De voorbeelden zijn getekend, niet gemeten.' },
      'onder-de-motorkap': { title: 'Onder de motorkap: hoe Roei-coach rekent', duration: '3:45', text: 'Van houdingsherkenning via het vinden van de halen naar de snelheden van benen, rug en armen, met boordroeien, de ergometerkoppeling en wat er met je video gebeurt.' }
    }
  },
  roeihaal: {
    seoTitle: 'Roeihaal per boottype | Roei-coach',
    seoDescription:
      'Geanimeerde uitleg van de roeihaal per boottype: kies skiff, dubbeltwee, twee zonder, vier of acht en zie hoe kracht, blad en rompsnelheid samen bewegen, ook bij een te late inpik of te vroeg trappen.',
    title: 'De haal per boottype',
    lead: 'Kies een boot en kijk hoe kracht en blad samen bewegen. De boot vaart naar rechts.',
    controls: { boat: 'Boot', force: 'Kracht', catch: 'Inpik', recovery: 'Herstel', reset: 'Alles goed', play: 'Afspelen', pause: 'Pauze', stroke: 'Haal' },
    alt: {
      film: 'Bovenaanzicht van de boot met bladbaan en meelopende krachtcurve',
      side: 'Zijaanzicht: de boot dompt mee met de gewichtsverplaatsing van de roeiers',
      speed: 'Snelheid van de romp tijdens haal en herstel',
      curve: (boat: string) => `Krachtcurve ${boat}`
    },
    boats: {
      '1x': { name: 'Skiff (1x)', cue: 'Vloeiend opbouwen, niet rukken', why: 'De traagste boot: het water loopt rustig langs. Een ruk wordt hier meteen slip.' },
      '2x': { name: 'Dubbeltwee (2x)', cue: 'Samen aanzetten, iets vlotter', why: 'Iets meer snelheid, dus iets eerder druk. Gelijk opbouwen telt zwaarder dan hard trekken.' },
      '2-': { name: 'Twee zonder (2-)', cue: 'Gelijke curves houden koers', why: 'Een te felle inpik van één roeier draait de boot. Stem jullie opbouw op elkaar af.' },
      '4x': { name: 'Dubbelvier (4x)', cue: 'Snel vastpakken, lang vasthouden', why: 'De boot loopt snel onder je weg. Een late inpik kost direct haallengte.' },
      '4-': { name: 'Vier zonder (4-)', cue: 'Vlotte opbouw, druk doortrekken', why: 'Vlot druk opbouwen met de benen en die overnemen met de romp.' },
      '8+': { name: 'Acht (8+)', cue: 'Direct druk, vroegste piek', why: 'De snelste boot: de meeste haast bij de inpik, en met acht man exact tegelijk.' }
    },
    handleMax: 'Handle: maximaal',
    modes: {
      goed: { name: 'Goede haal', cue: (_p: number) => '' },
      laat: { name: 'Te laat', cue: (p: number) => `${p}% hogere piek voor dezelfde arbeid` },
      piek: { name: 'Te piekerig', cue: (p: number) => `${p}% hogere piek en meer slip` }
    },
    cats: { op: 'op tijd', laat: 'te laat', veel: 'veel te laat', trap: 'te vroeg trappen' },
    recs: {
      even: { name: 'Gelijkmatig', say: 'Gelijk tempo naar voren' },
      snel: { name: 'Versneld', say: 'Rustig beginnen, steeds sneller' },
      kort: { name: 'Korte pauze, dan versneld', say: 'Rustig beginnen, steeds sneller' },
      pauze: { name: 'Lange pauze', say: 'Sneller oprijden om de pauze in te halen' }
    },
    phases: {
      early: ['Te vroeg getrapt', 'Benen trappen, blad nog in de lucht'],
      late: ['Te late inpik', 'Stil voorin, blad nog boven water'],
      hands: ['Herstel', 'Handen weg'],
      pause: ['Pauze', 'Stilzitten, boot laten lopen'],
      recovery: 'Herstel',
      feather: ['Blad klippen', 'Blad verticaal, verder oprijden'],
      ready: ['Klaar voor de inpik', 'Blad staat, direct plaatsen'],
      catch: ['Inpik', 'Blad bedekken, druk zetten'],
      legs: ['Benen', 'Doortrappen, romp stevig'],
      body: ['Romp', 'Druk vloeiend overnemen'],
      arms: ['Armen en uitpik', 'Druk houden, schoon eruit']
    },
    canvas: {
      notInWater: 'nog niet in het water',
      direction: 'Vaarrichting →',
      catchAngle: 'inpik',
      square: 'dwars',
      finishAngle: 'uitpik',
      down: 'omlaag',
      up: 'omhoog',
      stern: 'Hek',
      bow: 'Boeg',
      level: 'vlak',
      magnified: (zoom: number) => `dompen ${zoom}× uitvergroot`,
      missed: 'Mis',
      still: 'Stil',
      drive: 'Haal',
      recovery: 'Herstel',
      hullSpeed: 'Snelheid van de romp',
      dashedOnTime: 'stippellijn: op tijd',
      dashedEven: 'stippellijn: gelijkmatig',
      dashedGood: 'stippellijn: goede haal',
      lengthLost: (degrees: number) => `Te vroeg getrapt: ${degrees}° haallengte kwijt`,
      lateCatch: (how: string) => `Inpik ${how}: wel weerstand, geen druk`,
      peakAt: 'Piek op',
      straight: 'recht dwars',
      beforeSquare: 'vóór dwars',
      afterSquare: 'ná dwars',
      driveTime: 'Haaltijd',
      slip: 'Slipverlies',
      force: 'Kracht op het blad',
      handleSpeed: 'Handlesnelheid',
      back: 'terug'
    },
    weight: {
      label: 'Gewicht per roeier',
      kg: (m: number) => `${m} kg`,
      line: (mass: number, metres: number, cm: number) => {
        const where = metres === 0 ? 'gelijk' : `${Math.abs(metres)} m ${metres < 0 ? 'achter' : 'voor'}`
        const pitch = `${Math.abs(cm).toFixed(1).replace('.', ',')} cm ${cm < 0 ? 'minder' : 'meer'}`
        return `Met ${mass} kg en hetzelfde vermogen als een roeier van 80 kg: ${where} over 2000 m, en boeg en hek dompen ${pitch}.`
      },
      blade: 'Haaltijd, slipverlies, handlesnelheid en krachtcurve zijn gerekend bij de standaard bootsnelheid en veranderen niet met het gewicht.'
    },
    table: {
      catchHead: ['Inpik', 'Romp bij begin haal', '2000 m, tempo zakt', '2000 m, gelijk tempo'],
      recoveryHead: ['Herstel', 'Romp, laagste en hoogste', 'Top op de slide', 'Over 2000 m'],
      reference: 'referentie',
      equal: 'gelijk',
      behind: 'achter',
      ahead: 'voor',
      notApplicable: 'n.v.t.',
      missedPart: '(10% van de haal mis)',
      to: 'tot'
    },
    reaction: {
      title: 'Zo reageert de boot op herstel en inpik',
      catchTitle: 'Inpik',
      catchText:
        'Tijdens het oprijden loopt de romp extra hard door jouw beweging. Stop je voorin, dan valt dat weg. Is het blad er op dat moment nog niet, dan remt het water de boot verder af zonder dat er druk tegenover staat, en blijft het hek diep liggen. Je begint de volgende haal dus met een langzamere boot.',
      catchNotes: [
        { parts: [{ b: 'Tempo zakt:' }, { t: ' elke haal is even sterk, maar je maakt er minder per minuut. ' }, { b: 'Gelijk tempo:' }, { t: ' je haalt de wachttijd in door sneller op te rijden. Het verlies in meters is dan klein, maar je levert rust in. Het grootste verlies zit dus in de tijd zonder aandrijving.' }] },
        { parts: [{ b: 'Te vroeg trappen:' }, { t: ' je benen strekken al terwijl het blad nog in de lucht is. Je duwt de romp naar achteren zonder dat het blad de boot vooruit helpt, en het eerste deel van je haal is weg. Je trekt even hard als bij een goede haal, maar over minder lengte. Je levert dus ook minder arbeid, waardoor dit verlies niet één-op-één te vergelijken is met de late inpik.' }] }
      ],
      recoveryTitle: 'Herstel',
      recoveryNotes: [
        { parts: [{ b: 'De verschillen zijn klein.' }, { t: ' Bij gelijk vermogen, tempo en een goede haal schelen de vier stijlen hooguit zo’n 3 meter op 2000 meter.' }] },
        { parts: [{ b: 'Gelijkmatig:' }, { t: ' je rijdt het rustigst op en komt beheerst voorin aan. ' }, { b: 'Versneld:' }, { t: ' de rompsnelheid blijft het vlakst, maar je komt bijna twee keer zo snel aan. Dat afremmen kost energie die niet in de meters zit en die het voordeel kan opheffen. ' }, { b: 'Korte pauze, dan versneld:' }, { t: ' even stil na de uitpik met de handen weg, daarna opbouwen. ' }, { b: 'Lange pauze:' }, { t: ' de boot loopt eerst uit, daarna moet je de verloren tijd inhalen.' }] },
        { parts: [{ b: 'Dompen:' }, { t: ' zit je achterin de haal, dan ligt je gewicht richting boeg en zakt die. Rijd je op, dan komt de boeg omhoog en zakt het hek. De stijl verandert vooral wanneer dat gebeurt: rustig verspreid, of in één keer vlak voor de inpik.' }] }
      ],
      arrow: 'De rode pijl is de kracht van het water op het blad. Het witte spoor is de weg van het blad door het water: hoe dikker, hoe meer druk. De haal loopt vier keer vertraagd, het herstel iets sneller.',
      guideline: 'De krachtcurves zijn richtlijnen; de cijfers komen uit een model.',
      sourcesLink: 'Bekijk wat gemeten, berekend en aangenomen is.',
      handleTitle: 'Handlesnelheid:',
      handleText: 'de stippellijn is de snelheid waarbij het blad alleen met het water meeloopt. Pas als je handle sneller gaat, ontstaat er druk. De ruimte tussen de lijnen is de slip. In een snellere boot ligt die drempel hoger, ook al bij de inpik.'
    },
    startLink: {
      title: 'Vanuit stilstand',
      text: 'Bij de start versnelt de boot en gaat er in de eerste halen veel meer verloren aan slip.',
      link: 'Bekijk de start per boottype.'
    },
    curves: {
      title: 'Hoe groter en sneller de boot, hoe vroeger de druk',
      text: 'De vorm blijft een volle heuvel. Alleen de opbouw en de plaats van de piek verschuiven. De stippellijn is steeds de skiff.'
    },
    sources: {
      title: 'Bronnen: gemeten, berekend of aangenomen',
      measuredTitle: 'Gemeten in onderzoek',
      measured: [
        { text: 'Weerstand per boottype', ref: 1 },
        { text: 'Slipverlies in de skiff, 21,5%: hierop is het bladmodel geijkt', ref: 1 },
        { text: 'Een volle krachtcurve hangt samen met een beter bladrendement', ref: 1 },
        { text: 'Piek rond 20° vóór dwars bij mannen in de skiff', ref: 2 },
        { text: 'Lift en weerstand wisselen elkaar af tijdens de haal', ref: 3 }
      ],
      calculatedTitle: 'Berekend met mijn model',
      calculated: ['Bladbaan, haaltijd, handlesnelheid en slipverlies, bij constante bootsnelheid', 'Rompsnelheid en alle verschillen over 2000 m', 'Dompen, alleen uit gewicht en rompmaat'],
      calculatedNote: 'Blad- en rompmodel zijn niet gekoppeld. Lift, wervels, lucht achter het blad, golven en extra weerstand door dompen ontbreken.',
      assumedTitle: 'Aangenomen',
      assumed: ['De vorm van elke krachtcurve en het verschil per boot: richtlijnen, geen normen', 'Bootsnelheid op stevig clubniveau, riemhoeken en rompmaten', 'Roeiers van 80 kg, of het gewicht dat je instelt, die 0,6 m heen en weer bewegen; herstel van 1,5 s', 'Een zwaardere roeier legt de boot dieper: de weerstand stijgt met de wortel uit het totale gewicht. Een aanname, niet per boottype gemeten', 'De vier herstelstijlen, 0,10 en 0,25 s wachten, en 10% gemiste haal'],
      compareTitle: 'Wat je eerlijk kunt vergelijken',
      compare: [
        'Bij kracht, herstel en late inpik levert de roeier per haal evenveel arbeid. Te late kracht geeft dan geen extra slip, maar vraagt een hogere piek; te piekerige kracht kost ongeveer één procentpunt extra slip. Bij te vroeg trappen blijft de piekkracht gelijk en is de haal korter: daar levert de roeier dus ook minder arbeid.',
        'In het echt bouw je de handlesnelheid bij de inpik vanaf stilstand op, en schiet de handle bij te vroeg trappen vaak sneller door. Dat zit er niet in.'
      ],
      literatureTitle: 'Literatuur',
      literature: [
        { authors: 'Kleshnev, V. (1999).', title: 'Propulsive efficiency of rowing', url: 'https://ojs.ub.uni-konstanz.de/cpa/article/view/4054/3753', rest: '. ISBS-congres, p. 69–72. Metingen aan 21 ploegen. Volledig gelezen.' },
        { authors: 'Warmenhoven e.a. (2020).', title: 'Studie naar dolkracht en riemhoek bij skiffs en tweezonders', url: 'https://pmc.ncbi.nlm.nih.gov/articles/PMC7739831', rest: '. Frontiers in Sports and Active Living. Alleen via een samenvatting geraadpleegd.' },
        { authors: 'Grift, Tummers en Westerweel (2021).', title: 'Hydrodynamics of rowing propulsion', url: 'https://www.cambridge.org/core/product/C2B6C018FF1B7A677A1A1EC5FAE5B458', rest: '. Journal of Fluid Mechanics 918, A29. Deels gelezen.' }
      ]
    }
  },
  roeistart: {
    seoTitle: 'De start per boottype | Roei-coach',
    seoDescription:
      'Reken de roeistart haal voor haal uit per boottype: kies vermogen, gewicht, starttempo, haallengtes en krachtcurve en zie de tijd over 50 en 100 meter, het slipverlies en de kracht per haal.',
    title: 'De start per boottype',
    lead: 'Vanuit stilstand, haal voor haal. Stel de boot, de roeiers en de start in en kijk wat het met de eerste 100 meter doet.',
    backText: 'De haal op snelheid zie je bij',
    backLink: 'de haal per boottype.',
    controls: {
      boat: 'Boot',
      preset: 'Startlengtes',
      side: 'Inkorten',
      curve: 'Krachtcurve',
      force: 'Kracht per haal',
      power: 'Vermogen per roeier',
      mass: 'Gewicht per roeier',
      rate: 'Starttempo',
      best: 'Beste start',
      lengthsTitle: 'Lengte per haal',
      length: (n: number) => `Haal ${n}`,
      forceTitle: 'Kracht per haal, ten opzichte van op snelheid',
      forceLength: (n: number) => `Kracht haal ${n}`,
      massNote: 'Bij dezelfde watts is een zwaardere roeier langzamer, maar zwaardere roeiers kunnen meestal meer watts leveren.'
    },
    forces: { equal: 'Elke haal gelijk', build: 'Oplopend (80 tot 100%)', custom: 'Zelf instellen' },
    presets: { long: 'Meteen lang', build: 'Oplopend', half: 'Half, half, driekwart', five: 'Vijf halve halen', custom: 'Zelf instellen' },
    sides: { both: 'inpik en uitpik', catch: 'alleen bij de inpik' },
    slipCurve: 'Minste slip',
    units: {
      watt: (w: number) => `${w} W`,
      power: (w: number, n: number) => `${w} W (${n} N)`,
      kg: (m: number) => `${m} kg`,
      rate: (r: number) => `${r} halen per minuut`,
      percent: (p: number) => `${p}%`,
      seconds: (s: string) => `${s} s`
    },
    best: {
      gain: (name: string, gain: string) => `Beste start: ${name}. Over 100 meter ${gain} s sneller dan Meteen lang.`,
      none: (name: string) => `Snelste start: ${name}. Het verschil met Meteen lang is kleiner dan 0,1 s: dat scheelt praktisch niets.`,
      long: 'Snelste start: Meteen lang. Korter beginnen levert met deze instellingen niets op.',
      equalForce: 'Gerekend met de goede haal en elke haal even hard.'
    },
    result: {
      title: 'Jouw start',
      powerNote: 'Het vermogen is wat elke roeier op snelheid levert met volle, goede halen, gemiddeld over de hele cyclus (haal en herstel) en gemeten aan de handle. Daaruit volgt de piekkracht op snelheid. Een andere lengte of krachtcurve gebruikt dezelfde kracht; met Kracht per haal trek je in de eerste vijf halen harder of zachter.',
      force: 'Piekkracht aan de handle',
      split: '500 m-tijd op snelheid',
      t50: 'Eerste 50 meter',
      t100: 'Eerste 100 meter',
      rate: 'Tempo op snelheid',
      strokes: 'Tot 95% van de eindsnelheid',
      strokeCount: (n: number) => `${n} halen`,
      rateLimit: (set: number, real: string) => `Tempo ${set} haal je niet: haal en herstel duren te lang. Op snelheid kom je op tempo ${real}.`
    },
    compare: {
      title: 'Alle startvormen vergeleken',
      head: ['Start', '50 m', '100 m', 'Slip haal 1'],
      custom: 'Zelf ingesteld',
      note: 'Met jouw boot, vermogen, gewicht, tempo, krachtcurve en kracht per haal. Verschillen van een paar tienden zijn ongeveer de onzekerheid van het model. Het op en neer rijden van je eigen lichaam kost ook energie; dat zit er niet in, dus veel korte halen komen te gunstig uit.'
    },
    strokes: {
      title: 'Haal voor haal',
      text: 'De gemiddelde snelheid per haal (met de 500 m-tijd), het slipverlies en het vermogen dat je in die haal werkelijk levert. Watt cyclus is dat vermogen gemiddeld over de hele cyclus (haal en herstel), aan de handle; watt haal is gemiddeld over alleen de haal, en dus veel hoger. In de eerste haal is het veel minder: de boot ligt nog stil, dus je handle gaat langzaam. De haaltijden komen uit het model en zijn niet met gemeten starts vergeleken.',
      chart: { speed: 'Snelheid (m/s), met 500 m-tijd', slip: 'Slipverlies (%)', watts: 'Vermogen per roeier (W)', stroke: 'haal' },
      youTitle: 'Wat jij doet',
      youHead: ['Haal', 'Lengte', 'Haaltijd', 'Handle m/s', 'Piek N', 'Gem. N'],
      boatTitle: 'Wat de boot doet',
      boatHead: ['Haal', 'Slip', 'Watt cyclus', 'Watt haal', 'm/s', '500 m'],
      chartAlt: (first: string, last: string) => `Grafiek van snelheid, slipverlies en vermogen voor haal 1 tot en met 12. Haal 1: ${first}. Haal 12: ${last}. Alle waarden staan in de tabellen eronder.`,
      strokeAlt: (split: string, slip: string, watts: number) => `500 m-tijd ${split}, slipverlies ${slip}, ${watts} watt`
    },
    shape: {
      title: 'Goede haal of minste slip',
      text: 'Hoe zou de kracht eruit moeten zien om bij dezelfde arbeid per haal zo weinig mogelijk aan slip te verliezen? Vergelijk dat met de goede haal.',
      group: 'Welke haal',
      strokeButton: (n: number) => `Haal ${n}`,
      steadyButton: 'Op snelheid',
      good: 'goede haal',
      best: 'minste slip',
      force: 'Kracht aan de handle per roeier',
      slipLine: (parts: string[]) => `Slipverlies: ${parts.join(', ')}.`,
      part: (name: string, slip: string) => `${name} ${slip}`,
      steadyNote: (speed: string) => `Op snelheid houdt de boot steeds ${speed} aan, zoals bij de haal per boottype. Je instellingen tellen hier niet mee.`,
      warning: 'Dit is geen techniekadvies. Minste slip kijkt alleen naar het verlies in het water: het model weet niet hoe benen, rug en armen kracht leveren. Gemeten skiffeurs hebben hun piek rond 20° vóór dwars.',
      notes: [
        'Bij de start loopt de kracht voor de minste slip tijdens de haal op, met de piek ruim voorbij dwars, omdat de boot tijdens de haal versnelt. De winst is klein: in de eerste haal van de skiff van 52% naar 50% slip, bij haal 5 nog maar zo’n 0,2 procentpunt, en in geen enkele boot veel meer dan 2 procentpunt.',
        'Minste slip is niet hetzelfde als snelst. Zo’n haal duurt langer, en over 100 meter win je er in dit model niets mee: vaak ben je juist later.',
        'Bij een constante bootsnelheid is de vorm met de minste slip symmetrisch: de kracht volgt het kwadraat van de cosinus van de riemhoek, met de piek recht dwars. In de skiff gaat het slipverlies dan van 21,5% naar 20,8%, in de acht van 18,6% naar 17,7%.'
      ],
      alt: (which: string, lines: string[]) => `Kracht tegen riemhoek, ${which}. ${lines.join('. ')}.`,
      altLine: (name: string, force: number, angle: string, slip: string) => `${name}: piek ${force} newton ${angle}, slipverlies ${slip}`
    },
    weight: {
      title: 'Lichte of zware roeier',
      text: (power: number) => `Dezelfde start voor roeiers van 60 tot 100 kg, met jouw boot en startinstellingen. ${power} W van de schuif hoort hier bij een roeier van 80 kg.`,
      group: 'Vermogen van lichtere en zwaardere roeiers',
      scales: { watts: 'Evenveel watt', between: 'Daartussenin', perKg: 'Evenveel watt per kilo' },
      explain: {
        watts: 'Elke roeier levert evenveel watt.',
        between: 'Het vermogen groeit met het gewicht tot de macht 2/3. Dat is een vuistregel en niet bij roeiers gemeten.',
        perKg: 'Elke roeier levert evenveel watt per kilo.'
      },
      head: ['Roeier', 'Vermogen', '10 m', '100 m', '500 m'],
      note: 'Zwaardere roeiers kunnen meestal meer watts leveren. Hoeveel precies verschilt per roeier.',
      kg: (m: number) => `${m} kg`,
      at10: 'Over de eerste 10 meter',
      at100: 'Over 100 meter',
      atSpeed: 'Op snelheid (500 m-tijd)',
      faster: (where: string, best: number, diff: string, worst: number) => `${where} is de roeier van ${best} kg het snelst, ${diff} s sneller dan die van ${worst} kg.`,
      equal: (where: string) => `${where} maakt het gewicht vrijwel niets uit.`,
      lightEverywhere: 'De lichtste roeier is hier overal de snelste.',
      heavyEverywhere: 'De zwaarste roeier is hier overal de snelste.',
      lightFirst: 'De lichtste roeier is eerder weg, de zwaarste is op snelheid sneller.',
      heavyFirst: 'De zwaarste roeier is eerder weg, de lichtste is op snelheid sneller.'
    },
    sprint: {
      title: 'De eerste 20 seconden: snelle energie',
      store: 'In je spieren zit een kleine, snelle energievoorraad: fosfocreatine. Die is echt, maar “20 seconden zonder verzuring” niet. In een sprint van 6 seconden op de fiets was er al 57% van weg, en de glycolyse leverde ongeveer de helft van de anaerobe energie.',
      empty: 'Na 30 seconden voluit is er nog maar weinig van over.',
      acid: '“Verzuren” is de gangbare naam voor zware, brandende benen. Bij zeer zware inspanning hopen onder meer fosfaat en zuur (H+) zich op in de spier, en samen maken die je spieren tijdelijk minder krachtig.',
      use: 'Zo gebruik je die voorraad: start hard maar beheerst, ongeveer 10 tot 15 seconden, en zak dan bewust naar je racevermogen. Ons advies: let meer op tijdig terugschakelen dan op nog harder starten.',
      elite: 'Toproeiers varen de eerste 500 meter sneller dan de rest van hun race.',
      budget: 'Het is geen extra energie bovenop je race: je geeft vooral een deel van hetzelfde budget eerder uit. Over 2000 m scheelt het in dit model weinig: in de skiff een paar tienden, in de acht tot ongeveer een seconde. Dat valt binnen de onzekerheid.',
      pacing: 'In onderzoek hielp een snelle start bij een inspanning van 3 minuten op de fiets, maar niet bij een van 6 minuten.',
      planTitle: 'Startplan (schatting)',
      inputs: 'Boot, gewicht, tempo en startlengtes komen uit de balk bovenaan. Het tempo blijft in dit plan gelijk, met de goede haal.',
      seconds: 'Hard starten',
      secondsValue: (n: number) => `${n} s`,
      power: 'Racevermogen per roeier',
      ratio: 'Startvermogen ten opzichte van racevermogen',
      ratioValue: (r: string, w: number) => `${r} × (${w} W)`,
      settle: 'Terugschakelen in',
      strokes: (n: number) => `${n} halen`,
      advice: (chosen: number, n: number, hard: string) => `${chosen} s: dat zijn ${n === 1 ? '1 haal' : `${n} halen`} (${hard} s).`,
      settled: (z: number, total: string, watts: number) => `Zak daarna in ${z} halen naar racevermogen: na ${total} s zit je op ${watts} W.`,
      bands: { below: 'ruim binnen', within: 'ongeveer gelijk aan', above: 'meer dan' },
      used: (used: string, band: string, budget: string, low: string, high: string, mass: number) => `Extra werk in dit plan, harde halen en terugschakelen samen: ${used} kJ. Dat is ${band} de geschatte snelle voorraad van ${budget} kJ (marge ${low} tot ${high} kJ) voor ${mass} kg.`,
      above: 'Het extra komt dan vooral uit het proces dat lactaat maakt.',
      lactate: 'Ook binnen de voorraad maak je lactaat: de glycolyse doet vanaf het begin mee.',
      meter: (used: string, low: string, high: string) => `Extra werk ${used} kJ; geschatte voorraad ${low} tot ${high} kJ.`,
      meterLegend: 'Balk: het extra werk. Gearceerd: de marge van de geschatte voorraad.',
      hint: (seconds: string, n: number) => `Bij de middelste schatting van de voorraad past ongeveer ${seconds} s hard starten (${n === 1 ? '1 haal' : `${n} halen`}).`,
      hintNone: 'Bij de middelste schatting van de voorraad past in dit plan niet eens één harde haal.',
      take: 'Neem dit over',
      women: 'De schatting komt uit een sprintmodel; voor vrouwen is de voorraad ongeveer 23 J per kg, de onderkant van de marge. Het meet niet jouw eigen voorraad.',
      caption: (w: number) => `Vermogen per haal in dit plan. De streep is het racevermogen, ${w} W.`,
      head: ['Haal', 'Na', 'Vermogen'],
      standstill: 'De eerste halen kunnen onder het racevermogen liggen: de boot ligt dan nog stil.'
    },
    energy: {
      parts: { aerobic: 'met zuurstof', fast: 'snelle voorraad', lactate: 'zonder zuurstof, met lactaat' },
      estimate: (race: number) => `Schatting: berekend en niet gemeten, met het racevermogen van ${race} W uit het startplan. De drie energiebronnen werken vanaf de eerste haal tegelijk.`,
      chartSettings: (power: number) => `De hoogte van de balken volgt de balk bovenaan (${power} W per roeier op snelheid); de kleuren gebruiken ook het racevermogen van het startplan.`,
      planSettings: 'Balken en kleuren volgen de instellingen van het startplan. De streep is het racevermogen.',
      summary: 'Verdeling per haal in procenten',
      head: ['Haal', 'Met zuurstof', 'Snelle voorraad', 'Met lactaat', 'Voorraad over'],
      alt: (first: string, last: string) => `De vermogensbalken zijn verdeeld naar energiebron. Haal 1: ${first}. Haal 12: ${last}.`,
      share: (a: number, f: number, l: number) => `${a}% met zuurstof, ${f}% snelle voorraad, ${l}% met lactaat`
    },
    feel: {
      title: 'Zo voelt het in je benen',
      intro: 'De piekkracht aan je handle, vertaald naar een stang met kilo’s bij een squat: zo weet je hoe een haal voelt. Het is dezelfde soort belasting, maar een andere beweging: een haal is sneller, gaat horizontaal en eindigt met rug en armen.',
      method: 'We vergelijken de piekkracht op je voeten met het gewicht dat je in een squat omhoog houdt: de stang plus het deel van je lichaam dat meebeweegt, ongeveer 88%. Aan de handle heb je 60 tot 70% van de kracht op het voetenbord. Dat is gemeten bij gelijkmatig roeien, niet bij starts, dus het is een schatting. Het vertaalt kracht en schrijft niet voor wat je moet tillen.',
      safety: 'Deze gewichten zijn een trainingsvoorstel, geen meting van wat je in de boot doet. Gebruik ze alleen als je minstens een jaar ervaring hebt met krachttraining en de squat technisch goed beheerst, bij voorkeur met begeleiding. Train met veiligheidssteunen of een spotter. Stop de serie zodra je rug bol trekt of de stang duidelijk langzamer gaat. Heb je rugpijn, of had je die kort geleden? Doe deze training dan niet en overleg eerst met een (sport)fysiotherapeut of arts. Bij uitstralende pijn, krachtverlies of een doof gevoel: stop en neem contact op met een arts. Bij problemen met plassen of een doof gevoel rond het zitvlak: zoek direct spoedhulp. Ben je jonger dan 18? Gebruik deze kilo’s niet; train onder begeleiding van een trainer, met techniek eerst.',
      caption: (mass: number) => `Van piekkracht naar squat, voor een roeier van ${mass} kg`,
      head: ['Piekkracht aan de handle', 'Squat (stang)', 'Marge'],
      newton: (n: number) => `${n} N`,
      nearest: (n: number) => `dichtst bij jouw ${n} N op snelheid`,
      kilos: (kg: number) => `${kg} kg`,
      range: (low: number, high: number) => `${low}–${high} kg`,
      ownWeight: 'je eigen gewicht is genoeg',
      body: (kg: number) => `In een squat til je ook ongeveer 88% van je eigen gewicht mee: voor deze roeier ${kg} kg, bovenop de stang.`,
      listTitle: 'Jouw start, haal voor haal',
      stroke: (n: number) => `Haal ${n}`,
      atSpeed: 'Op snelheid',
      about: (kg: number) => `ongeveer ${kg} kg`,
      up: (time: string) => `omhoog in ${time}`,
      detail: (force: number, range: string) => (range ? `${force} N, marge ${range}` : `${force} N`),
      longer: 'In haal 1 ligt de boot nog stil, dus daar duurt dezelfde kracht veel langer.'
    },
    training: {
      title: 'Trainen op de start',
      intro: 'Een voorstel om de eerste vijf halen te trainen. Het is in deze vorm niet in onderzoek getest: de volgorde komt uit het model, de hoeveelheden zijn een inschatting als coach. Algemene krachttraining heeft maar een klein effect op de roeiprestatie.',
      barTitle: 'Startserie met de stang',
      bar: [
        'Eén squat per haal, in de volgorde van de eerste vijf halen, met de kilo’s hierboven als richtlijn. Nooit zwaarder dan wat je met goede techniek minstens 3 tot 5 keer kunt tillen.',
        'Laat de stang beheerst zakken en kom zo snel mogelijk omhoog.',
        '15 tot 30 seconden om schijven te wisselen, 3 tot 4 minuten rust tussen de series.',
        'Begin met 3 series en bouw op tot 5, één keer per week en niet de dag na een zware beentraining. Stop als de stang duidelijk langzamer gaat.',
        'Eenvoudige versie: 2 herhalingen op 80% van je maximum, 2 op 60% en 1 à 2 sprongen met alleen je lichaamsgewicht.'
      ],
      ergoTitle: 'Op de ergometer',
      ergo: '3 tot 5 keer 5 tot 7 maximale halen vanuit een stilstaand vliegwiel, met 4 minuten rust en je gewone, vaste drag factor. De monitor kan in de eerste halen te weinig aangeven.',
      ergoStrength: 'Over kracht en snelheid bij vijf en tien maximale halen op de ergometer is apart onderzoek gedaan.',
      waterTitle: 'Op het water',
      water: '4 tot 6 starts van 5 halen, later van 10, met 3 tot 4 minuten rustig roeien ertussen. Begin op ongeveer 80% inzet.',
      strengthTitle: 'Basiskracht',
      strength: 'Eén keer per week squat of leg press, 3 tot 4 series van 4 tot 6 herhalingen op 75 tot 80% van je maximum, en bench pull 3 tot 4 series van 5.',
      duration: 'Houd het hele plan 6 tot 8 weken aan, met elke vierde week rustiger.',
      fastTitle: 'De snelle voorraad trainen',
      fastSprints: '4 tot 6 keer 10 seconden voluit vanuit stilstand (6 tot 7 halen), met 3 tot 4 minuten heel rustig ertussen. Het bewijs is indirect en komt van fietsen, niet van roeien.',
      fastPlan: '4 tot 5 keer het startplan: terugschakelen, dan 45 tot 60 seconden op racevermogen, met 5 minuten rustig ertussen. Dit is een keuze als coach. Probeer na het terugschakelen binnen 5% van je racevermogen te blijven.',
      fastWarmup: 'Warm eerst goed op, met ook wat hard werk, en rond dat ruim voor de start af.',
      fastSafety: 'Doe dit alleen als je gezond en goed opgewarmd bent. Stop en zoek medische hulp bij pijn op de borst, flauwvallen of ongewoon benauwd zijn.'
    },
    lessons: {
      title: 'Wat de start laat zien',
      points: [
        'Meer vermogen versnelt altijd sneller. Er is geen ideaal wattage om weg te komen.',
        'In de eerste haal gaat ongeveer de helft van je arbeid verloren aan slip, daarna ongeveer 30%, 25% en 22%, en vanaf de vijfde haal ongeveer 20%. Rustig beginnen bespaart geen slip: het verlies hangt nauwelijks af van hoe hard je trekt, je komt alleen langzamer op gang.',
        'Helemaal zonder slip kan niet: het blad moet door het water bewegen om kracht te maken.',
        'Een paar kortere eerste halen kunnen een paar tienden opleveren. Alleen bij de inpik inkorten werkt in dit model beter dan aan beide kanten en geeft in de eerste haal veel minder extra slip. Blijf je halve halen maken, dan ben je langzamer.',
        'Het starttempo is een maximum. Een korte haal levert minder arbeid, en bij hetzelfde tempo haal je dat niet in.'
      ]
    },
    sources: {
      title: 'Bronnen: gemeten, berekend of aangenomen',
      measuredTitle: 'Gemeten in onderzoek',
      measured: [
        { text: 'Weerstand per boottype', ref: 1 },
        { text: 'Slipverlies in de skiff, 21,5%: hierop is het bladmodel geijkt', ref: 1 },
        { text: 'Piek rond 20° vóór dwars bij mannen in de skiff', ref: 2 },
        { text: 'De kracht aan de handle is in de boot 30 tot 40% lager dan op het voetenbord (gelijkmatig roeien, 5 vrouwen)', ref: 3 },
        { text: 'Kracht, snelheid en vermogen bij vijf en tien maximale halen op de ergometer', ref: 4 },
        { text: 'Overzicht van krachttesten en krachttraining voor roeiers', ref: 5 },
        { text: 'De Concept2-monitor geeft in de eerste halen te weinig vermogen aan', ref: 6 },
        { text: 'Fosfocreatine en glycolyse bij een sprint van 6 seconden op de fiets', ref: 7 },
        { text: 'Fosfocreatine na een fietssprint van 30 seconden', ref: 8 },
        { text: 'Grootte van de snelle voorraad uit een sprintmodel voor hardlopen: 376 J per kg bij mannen, 259 bij vrouwen', ref: 9 },
        { text: 'Tempoverdeling van toproeiers over 2000 m', ref: 10 },
        { text: 'Snelle start bij 3 en bij 6 minuten fietsen', ref: 11 },
        { text: 'Fosfaat en H+ verminderen samen de kracht van spieren', ref: 12 },
        { text: 'Sprintjes van 10 seconden op de fiets verbeteren het prestatievermogen', ref: 13 }
      ],
      calculatedTitle: 'Berekend met mijn model',
      calculated: ['De verdeling van het vermogen per haal over zuurstof, snelle voorraad en lactaat (schatting)', 'Het startplan: vermogen per haal en het extra werk (schatting)', 'De vertaling van kracht aan de handle naar squatkilo’s', 'De start vanuit stilstand, haal voor haal: de kracht op het blad versnelt de boot, met romp en roeiers als één massa', 'Tijden, 500 m-tijden, slipverlies, haaltijd, handlesnelheid en vermogen per haal', 'De krachtvorm met de minste slip'],
      calculatedNote: 'De weerstand stijgt met het totale gewicht van boot en roeiers. Lift, wervels, lucht achter het blad, golven en het dompen van de boot ontbreken.',
      assumedTitle: 'Aangenomen',
      assumed: [
        'De vorm van de krachtcurves: richtlijnen, geen normen',
        'Geen wind, golven of vermoeidheid',
        'Een zwaardere roeier legt de boot dieper: de weerstand stijgt met de wortel uit het totale gewicht. Dat verband is een aanname en niet per boottype gemeten; golf- en luchtweerstand zijn niet apart geschaald',
        'Voor de squatkilo’s: de verhouding tussen handle en voetenbord geldt ook bij de start, en ongeveer 88% van je lichaam beweegt mee',
        'Herstel van minstens 0,65 s na een volle haal en iets korter na een korte haal, en nooit sneller dan het starttempo',
        'Het bladmodel is geijkt op snelheid en niet vanuit stilstand: de eerste halen zijn het minst zeker',
        'De energie om je eigen lichaam over de slide te bewegen ontbreekt: veel korte halen komen daardoor te gunstig uit',
        'Startplan: een voorraad voor extra werk van 33 J per kg (marge 23 tot 50), uit 376 J per kg × 22% rendement × 40% beschikbaar voor extra werk. Die 40% is onze eigen aanname',
        'Startplan: startvermogen 1,3 tot 1,7 keer het racevermogen (r), terugschakelen in 3 tot 8 halen (z), steeds hetzelfde tempo',
        'Startplan: 13 seconden hard starten is een gekozen beginwaarde',
        'Energieverdeling: met zuurstof loopt het vermogen met een tijdconstante van 27 s op tot hooguit 86% van het racevermogen; de snelle voorraad is 376 J per kg × 22% en levert 0,7 keer het deel dat er nog in zit van wat zonder zuurstof nodig is, zonder aanvulling. De 0,7 komt uit een fietssprint van 6 seconden (Gaitanos); de 27 s, de 86% en het toepassen op een roeistart zijn aannames',
        'Niet vergeleken met gemeten starts, ook de haaltijden niet; de 500 m-tijden zijn waarschijnlijk wat optimistisch, het meest in de acht'
      ],
      compareTitle: 'Wat je eerlijk kunt vergelijken',
      compare: ['Vergelijk instellingen met elkaar, niet de tijden met je eigen stopwatch. Verschillen van een paar tienden zijn ongeveer de onzekerheid van het model.'],
      literatureTitle: 'Literatuur',
      literature: [
        { authors: 'Kleshnev, V. (1999).', title: 'Propulsive efficiency of rowing', url: 'https://ojs.ub.uni-konstanz.de/cpa/article/view/4054/3753', rest: '. ISBS-congres, p. 69–72. Metingen aan 21 ploegen. Volledig gelezen.' },
        { authors: 'Warmenhoven e.a. (2020).', title: 'Studie naar dolkracht en riemhoek bij skiffs en tweezonders', url: 'https://pmc.ncbi.nlm.nih.gov/articles/PMC7739831', rest: '. Frontiers in Sports and Active Living. Alleen via een samenvatting geraadpleegd.' },
        { authors: 'Kleshnev, V. (2005).', title: 'Comparison of on-water rowing with its simulation on Concept2 and RowPerfect machines', url: 'https://ojs.ub.uni-konstanz.de/cpa/article/view/853/779', rest: '. ISBS-congres, p. 130–133. Metingen bij 5 vrouwen. Volledig gelezen.' },
        { authors: 'Hartmann e.a. (1993).', title: 'Peak force, velocity, and power during five and ten maximal rowing ergometer strokes by world class female and male rowers', url: 'https://europepmc.org/article/MED/8262708', rest: '. International Journal of Sports Medicine. Alleen samenvatting gelezen.' },
        { authors: 'Lawton e.a. (2011).', title: 'Strength testing and training of rowers: a review', url: 'https://europepmc.org/article/MED/21510717', rest: '. Sports Medicine. Alleen samenvatting gelezen.' },
        { authors: 'Treff e.a. (2021).', title: 'Initial evaluation of the Concept-2 rowing ergometer’s accuracy using a motorized test rig', url: 'https://www.frontiersin.org/journals/sports-and-active-living/articles/10.3389/fspor.2021.801617/full', rest: '. Frontiers in Sports and Active Living 3 (online januari 2022). Deels gelezen.' },
        { authors: 'Gaitanos e.a. (1993).', title: 'Human muscle metabolism during intermittent maximal exercise', url: 'https://europepmc.org/article/MED/8226473', rest: '. Journal of Applied Physiology. Alleen samenvatting gelezen.' },
        { authors: 'Bogdanis e.a. (1996).', title: 'Contribution of phosphocreatine and aerobic metabolism to energy supply during repeated sprint exercise', url: 'https://europepmc.org/article/MED/8964751', rest: '. Journal of Applied Physiology. Alleen samenvatting gelezen.' },
        { authors: 'Briand e.a. (2025).', title: 'Quantifying metabolic energy contributions in sprint running: a novel bioenergetic model', url: 'https://europepmc.org/article/MED/40536521', rest: '. European Journal of Applied Physiology. Alleen samenvatting gelezen.' },
        { authors: 'Garland, S.W. (2005).', title: 'An analysis of the pacing strategy adopted by elite competitors in 2000 m rowing', url: 'https://europepmc.org/article/MED/15618339', rest: '. British Journal of Sports Medicine. Alleen samenvatting gelezen.' },
        { authors: 'Bailey e.a. (2011).', title: 'Fast-start strategy improves VO2 kinetics and high-intensity exercise performance', url: 'https://europepmc.org/article/MED/20689463', rest: '. Medicine and Science in Sports and Exercise. Alleen samenvatting gelezen.' },
        { authors: 'Sundberg en Fitts (2019).', title: 'Bioenergetic basis of skeletal muscle fatigue', url: 'https://europepmc.org/article/MED/31342000', rest: '. Current Opinion in Physiology. Alleen samenvatting gelezen.' },
        { authors: 'Hazell e.a. (2010).', title: '10 or 30-s sprint interval training bouts enhance both aerobic and anaerobic performance', url: 'https://europepmc.org/article/MED/20424855', rest: '. European Journal of Applied Physiology. Alleen samenvatting gelezen.' }
      ]
    }
  },
  shots: {
    seoTitle: 'Schermafbeeldingen van Roei-coach',
    seoDescription: 'Zo ziet de app eruit: live, opname analyseren, O-diagram, web, kentallen en ploeganalyse.',
    title: 'Zo ziet de app eruit',
    lead: 'Echte schermafbeeldingen uit de app, uit testopnames van roeiers.',
    groups: { live: 'Live en opname', analyse: 'Analyse', crew: 'Ploeg' },
    // De afbeeldingen zelf staan in data/screenshots.ts.
    items: {
      home: { alt: 'Startscherm met de knoppen Live, Galerij en Analyse', caption: 'Het startscherm: Live, Galerij of Analyse.' },
      live: { alt: 'Live-scherm in landschap: slagfrequentie, splittijd en snelheid over een roeier in een boot op het water', caption: 'Live: slagfrequentie en gps-split terwijl je filmt. De app waarschuwt als de roeier te klein in beeld is.' },
      kiezen: { alt: 'Een stilstaand beeld waarop de roeier is aangetikt, met keuzes voor het aantal roeiers', caption: 'Eén tik op de roeier is genoeg om de analyse te starten.' },
      speler: { alt: 'Speler met de analysevideo: hand- en rugspoor over de roeier, krachtbron-grafiek eronder', caption: 'Opname analyseren: de volgcamera en het spoor van de hand, met de krachtbron (benen, rug, armen) eronder.' },
      kentallen: { alt: 'Kerntabel met tempo, stuwtijd, recovertijd, ritme, haallengte en het aandeel benen, rug en armen', caption: 'Kentallen per sessie: tempo, stuwtijd, ritme, haallengte en het aandeel van benen, rug en armen.' },
      odiagram: { alt: 'Tempo-grafiek per haal en het O-diagram met snelheden van handvat, benen, rug en armen', caption: 'Het O-diagram, hier het gemiddelde van de vijf meest consistente halen.' },
      'odiagram-alle': { alt: 'O-diagram met alle halen over elkaar', caption: 'Alle halen over elkaar: hoe consistent is de roeier?' },
      snelheden: { alt: 'Snelheden in de tijd en het web met tien kentallen als percentage van de referentie', caption: 'Snelheden in de tijd en het web van tien kentallen.' },
      web: { alt: 'Web met kentallen en een tabel met gemiddelde, referentie en verschil', caption: 'Het web en de kentabel: groen is beter, rood is slechter dan de referentie.' },
      ploeg: { alt: 'Ploeganalyse: tijdlijn met per haal het verschil in ms ten opzichte van de slag', caption: 'Ploeganalyse: per haal de catch en finish van elke roeier ten opzichte van de slag, in ms.' },
      'ploeg-curven': { alt: 'Ploeganalyse: curven van heup, handvat en romp per plaats over elkaar', caption: 'Curven van alle plaatsen over elkaar, met één tijdas, plus het PDF-rapport.' }
    },
  },
  help: {
    seoTitle: 'Hulp en handleiding: zo filmt en analyseer je met Roei-coach',
    seoDescription: 'Camerapositie, de roeier aantikken, het voetenbord, plaats kiezen in een ploeg en wat de banden en het teken ≈ betekenen.',
    title: 'Hulp en handleiding',
    lead: 'De kwaliteit van de analyse hangt vooral af van het beeld. Met een goede opname krijg je betere cijfers dan met de mooiste instellingen.',
    toc: 'Op deze pagina',
    sections: {
      camera: {
        title: 'Camerapositie',
        intro: 'Filmen doe je zo:',
        items: [
          'Zijaanzicht: de camera staat loodrecht op de vaarrichting, zodat je de roeier van opzij ziet. Schuin van voren of achteren werkt veel slechter.',
          'Telefoon liggend (landschap), zodat de boot het beeld vult.',
          'Dichtbij genoeg: de roeier moet duidelijk in beeld zijn. Is hij te klein, dan waarschuwt de app, en zoom je in of kom je dichterbij. Een klein figuurtje geeft onbetrouwbare cijfers.',
          'Stabiel: gebruik een telefoonhouder of klem op je stuur of in de coachboot. Een beetje trilling kan, maar een wild bewegend beeld niet.',
          'Meebewegen mag: op de fiets of in de coachboot met ongeveer dezelfde snelheid als de roeier. De gps-snelheid is dan een goede benadering.',
          'Houd de roeier de hele tijd in beeld, minstens tien halen achter elkaar. Hoe langer, hoe beter het gemiddelde.'
        ]
      },
      tap: {
        title: 'De roeier aantikken',
        intro: 'De app weet niet wie jij wilt volgen. Daarom tik je op de roeier:',
        items: [
          'Live: tik op de roeier om te beginnen.',
          'Opname analyseren: kies een stilstaand beeld waarop de roeier goed zichtbaar is. Verschuif het beeld met de balk en tik op de roeier. Het gestippelde kader is het startkader van de volgcamera.',
          'Staat er een foutmelding dat er geen persoon is gevonden? Kies een ander beeld of tik opnieuw.'
        ]
      },
      footboard: {
        title: 'Het voetenbord',
        text: 'Het voetenbord is het vaste punt in de boot waartegen de roeier afzet. De app gebruikt het om de beweging van de benen te meten. Je hoeft het niet aan te wijzen: de app zoekt het bootpunt zelf. Wil je de schatting verbeteren, tik dan op "Voetenbord aanwijzen" en tik op de plek waar de voeten staan. Je kunt het later verplaatsen of wissen.'
      },
      crew: {
        title: 'Een ploeg analyseren: plaats kiezen',
        text: 'Bij een tweetal of een vierkant analyseert de app elke roeier los, met een eigen kader per plaats. Kies het aantal roeiers (bijvoorbeeld 2 of "+ plaats") en tik op elke roeier. De slag is de referentie: de timing van de andere plaatsen wordt als verschil in milliseconden ten opzichte van de slag getoond. Tik in de grafiek op een haal of een plaats om één roeier uit te lichten. Meerdere roeiers van opzij overlappen elkaar; hoe verder uiteen in beeld, hoe beter het werkt.'
      },
      reading: {
        title: 'Wat betekenen de banden en het teken ≈?',
        items: [
          { term: 'Grijze band', text: 'In de grafieken is de grijze band de middelste helft (p25 tot p75) van de betrouwbare halen. De lijn is de mediaan. Een smalle band betekent een regelmatige roeier, een brede band een wisselende haal. De oranje lijn is de haal die je zelf hebt gekozen.' },
          { term: 'Grijze stip', text: 'Een open of grijze punt is een onzekere haal: hij komt niet in het gemiddelde.' },
          { term: '≈ (indicatief)', text: 'Een kental met ≈ is gevoelig voor de catch- en finishtijden of voor de piekkeuze. Gebruik het als richting.' },
          { term: 'Groen en rood', text: 'In de kentabel is groen beter en rood slechter dan de referentie (het sessiegemiddelde of een andere sessie). Het zegt niets over goed of fout roeien op zich.' },
          { term: 'Plaatsingstijd en uitdraaitijd', text: 'Gemeten op het handvat, niet aan het blad. Het is geen bladmeting en altijd indicatief.' }
        ]
      },
      sharing: {
        title: 'Delen',
        text: 'Je kunt een analysevideo of het PDF-rapport delen via het deelmenu van je telefoon, bijvoorbeeld naar WhatsApp. Er wordt niets gedeeld zonder dat jij dat kiest.'
      }
    },
    contactTitle: 'Nog een vraag?',
    contactText: 'Stuur een bericht via het contactadres in de privacyverklaring.'
  },
  analyse: {
    seoTitle: 'Analyseer een video: roeitechniek in je browser | Roei-coach',
    seoDescription: 'Kies een opname van een roeier in zijaanzicht, tik op de roeier en krijg slagfrequentie, O-diagram en de bijdrage van benen, rug en armen. De video blijft op je eigen computer.',
    title: 'Analyseer een video',
    lead: 'Kies een opname van een roeier in zijaanzicht, tik op de roeier en krijg dezelfde analyse als in de app: slagfrequentie, kentallen, het O-diagram en de bijdrage van benen, rug en armen.',
    privacy: 'Je video blijft op je eigen computer; er wordt niets geüpload.',
    privacyMore: 'De analyse draait helemaal in je browser, met programmabestanden en een model die van deze website zelf komen. Er zijn geen cookies, geen analysediensten en geen server die je video ziet. Sluit je het tabblad, dan is alles weg.',
    privacyLink: 'Lees de privacyverklaring',
    onlySide: 'Deze pagina analyseert één roeier in zijaanzicht. Ploegen, drone-opnames en het markeren van halen zitten er niet in; die vind je in de app.',
    tipsTitle: 'Zo maak je een goede opname',
    tips: [
      'Zijaanzicht: de camera staat loodrecht op de vaarrichting. Schuin van voren of achteren geeft onbetrouwbare cijfers.',
      'Dichtbij genoeg: de roeier moet groot in beeld zijn (zoom in of kom dichterbij). Een klein figuurtje geeft onbetrouwbare cijfers.',
      'Een stabiel beeld, liefst 30 beelden per seconde of meer, en de roeier in beeld van begin tot eind.'
    ],
    tipsHelp: 'Meer tips staan op de hulppagina',
    unsupportedTitle: 'Je browser kan dit niet',
    unsupported: {
      wasm: 'Je browser ondersteunt WebAssembly niet. Gebruik een recente versie van Chrome, Edge, Firefox of Safari.',
      webgl: 'Je browser (of je computer) biedt geen WebGL. De analyse heeft dat nodig. Zet hardwareversnelling aan in de instellingen van je browser of probeer een andere browser, bijvoorbeeld een recente Chrome.',
      video: 'Je browser kan geen video in het geheugen afspelen (object-URL). Gebruik een recente browser.'
    },
    noscript: 'Voor deze pagina is JavaScript nodig.',
    loading: 'Pagina laden…',
    chooseVideo: 'Kies een video',
    chooseOther: 'Andere video kiezen',
    dropHint: 'of sleep een videobestand hierheen',
    notVideo: 'Dit lijkt geen videobestand. Kies een MP4-, MOV- of WebM-bestand.',
    cannotPlay: 'Deze video kan niet worden afgespeeld in je browser. Probeer een MP4-bestand (H.264) of een andere browser. Opnames van sommige telefoons (HEVC/H.265) werken niet overal.',
    fileInfo: (name: string, dur: string, w: number, h: number) => `${name}: ${dur}, ${w} x ${h} pixels`,
    stepPick: '1. Kies een beeld en tik op de roeier',
    pickHint: 'Schuif naar een beeld waarop de roeier goed zichtbaar is en tik op de roeier. Het gestippelde kader is het startkader van de volgcamera. De analyse begint bij dit beeld.',
    scrubber: 'Beeld kiezen',
    tapMarked: 'Roeier aangetikt. Tik ergens anders om te verplaatsen.',
    tapNeeded: 'Tik op de roeier om te beginnen.',
    footTitle: 'Voetenbord aanwijzen (optioneel)',
    footHint: 'Tik op de plek in de boot waar de voeten staan. De analyse zoekt dat bootpunt anders zelf.',
    footButton: 'Voetenbord aanwijzen',
    footPicking: 'Tik nu op het voetenbord…',
    footClear: 'Voetenbord wissen',
    stepRange: '2. Welk deel analyseren?',
    longWarning: (dur: string) => `Deze video duurt ${dur}. Een lange video kost veel tijd en geheugen. Analyseer liever een stuk van 30 tot 60 seconden.`,
    rangeWhole: (dur: string) => `Tot het einde van de video (${dur})`,
    range30: '30 seconden vanaf het gekozen beeld',
    range60: '60 seconden vanaf het gekozen beeld',
    rangeFrom: (start: string) => `Begint bij ${start}.`,
    estimate: (n: number, mins: string) => `${n} beelden; op een gewone computer duurt dat ongeveer ${mins}. De verwachte tijd wordt tijdens de analyse bijgewerkt.`,
    advancedTitle: 'Instellingen',
    cpuOnly: 'Alleen de processor gebruiken (trager, maar soms stabieler). Standaard probeert de pagina eerst de videokaart.',
    start: 'Analyse starten',
    cancel: 'Annuleren',
    modelNoticeTitle: 'Voordat de analyse begint',
    modelNotice: 'De analyse gebruikt een nauwkeurig model van ongeveer 31 MB. Dat wordt eenmalig gedownload en de analyse duurt langer (vooral op een telefoon of oudere laptop). Alles blijft op je eigen apparaat.',
    phaseLoading: 'Model laden…',
    phaseDownloading: (pct: number, mb: string) => `Model downloaden… ${pct}% van ${mb} MB`,
    phaseRunning: (done: number, total: number) => `Beeld ${done} van ${total}`,
    phaseComputing: 'Halen en kentallen berekenen…',
    eta: (left: string) => `nog ongeveer ${left}`,
    runningNote: 'Houd dit tabblad open. De video wordt beeld voor beeld in je browser verwerkt; er wordt niets verstuurd.',
    cancelled: 'Geannuleerd. Je kunt opnieuw beginnen.',
    error: (m: string) => `De analyse is mislukt: ${m}`,
    errorHint: 'Probeer het opnieuw, met "Alleen de processor gebruiken" aan of met een korter stuk video.',
    gpuFallback: 'De videokaart werkte niet; de analyse draaide op de processor.',
    resultTitle: 'Resultaat',
    resultMeta: (n: number, delegate: string, secs: string) => `${n} beelden verwerkt op ${delegate} in ${secs}.`,
    delegateGpu: 'de videokaart',
    delegateCpu: 'de processor',
    noPersonFrames: (n: number, total: number) => `Roeier in ${total - n} van ${total} beelden herkend.`,
    again: 'Opnieuw analyseren',
    newVideo: 'Andere video',
    download: 'Resultaten downloaden (JSON)',
    noStrokes: 'Geen halen gevonden. De roeier is waarschijnlijk niet goed herkend; kies een ander beeld en tik opnieuw op de roeier.',
    small: 'De roeier is klein in beeld; de cijfers zijn daardoor onzekerder. Zoom in of kom dichterbij bij de volgende opname.',
    verdict: {
      good: 'Betrouwbaar',
      few: 'Voorzichtig lezen',
      none: 'Niet betrouwbaar',
      goodText: (n: number) => `De cijfers zijn het gemiddelde van de ${n} meest representatieve betrouwbare halen.`,
      fewText: (n: number) => `Let op: slechts ${n} goede halen in het gemiddelde. Lees de gemiddelden met grote voorzichtigheid.`,
      noneText: 'Geen enkele haal is betrouwbaar genoeg voor een gemiddelde. Het tempo hieronder is wel een schatting; kentallen, O-diagram en aandelen worden niet getoond.',
      strokesLine: (n: number, ok: number, unsure: number) => `${n} halen: ${ok} betrouwbaar, ${unsure} onzeker.`,
      hipMean: 'Bootreferentie: heupgemiddelde (benadering). Beenstand en bewegingsvolgorde zijn daarom onzeker.',
      hull: (pct: string) => `Bootreferentie: romp-volgen (${pct}% van de beelden gemeten).`
    },
    playerTitle: 'Beeld met skelet',
    play: 'Afspelen',
    pause: 'Pauzeren',
    jumpTo: 'Spring naar haal',
    viewFollow: 'Weergave: volg roeier',
    viewWhole: 'Weergave: heel beeld',
    skeletonNote: 'Het beeld volgt de roeier (zoals in de app); links onder staat het hele beeld. Het skelet is een schatting per beeld. Het gestippelde kader is de volgcamera.',
    figuresTitle: 'Kerncijfers',
    figures: {
      strokes: 'Halen',
      strokesV: (n: number, ok: number, unsure: number) => `${n} (${ok} betrouwbaar, ${unsure} onzeker)`,
      spm: 'Tempo',
      spmV: (m: string, sd: string) => `${m} ± ${sd} spm`,
      ratio: 'Drive : recover',
      ratioV: (r: string) => `1 : ${r}`,
      length: 'Haallengte',
      lengthV: (v: string) => `${v} T`,
      drive: 'Stuwtijd',
      recover: 'Recovertijd',
      slide: 'Sliderlengte',
      slideV: (m: string, sd: string) => `${m} ± ${sd} T`,
      placement: 'Plaatsingstijd (handvat)',
      extraction: 'Uitdraaitijd (handvat)',
      ms: (v: string) => `${v} ms`,
      sec: (v: string) => `${v} s`,
      none: 'geen waarde',
      quality: 'Beeldkwaliteit',
      qualityV: (px: number, fps: string, err: string) => `romp ${px} px · ${fps} beelden/s · geschatte foutmarge ± ${err} T`
    },
    figuresNote: 'T is de afstand schouder-heup van de roeier in beeld (ca. 0,29 x de lichaamslengte); zonder lengte van de roeier blijven lengtes in T en snelheden in T/s. ≈ is indicatief: gevoelig voor de catch- en finishtijden of de piekkeuze. De foutmarge is een schatting (aangenomen ruis van 2 pixels per punt), niet gemeten tegen een referentie. Plaatsings- en uitdraaitijd zijn aan het handvat gemeten, niet aan het blad.',
    sharesTitle: 'Bijdrage aan de haal',
    sharesHint: 'Aandeel van benen, rug en armen in de handvatverplaatsing, gemiddeld over de gekozen halen.',
    shares: { legs: 'benen', trunk: 'rug', arms: 'armen' },
    odTitle: 'O-diagram',
    odHint: 'Horizontaal: waar het handvat in de haal is (0% = inpik, 100% = uitpik). Verticaal: snelheid in T/s. De haal loopt boven de nul, de recover eronder; zwart is het handvat, blauw de benen, oranje de rug, rood de armen. Zo zie je wie wanneer werk doet. Gemiddelde van de gekozen halen.',
    odLegend: (n: number, list: string) => `Gemiddelde van ${n} halen (${list}).`,
    odAxisX: 'Positie van het handvat in de haal (%)',
    odAxisY: 'Snelheid (T/s)',
    odCatch: 'Inpik',
    odFinish: 'Uitpik',
    odDrive: 'Haal',
    odRecover: 'Recover',
    odHandle: 'Handvat',
    odAlt: 'O-diagram: snelheid van handvat, benen, rug en armen tegen de positie van het handvat in de haal',
    odNone: 'Het O-diagram ontbreekt: er zijn geen betrouwbare halen met een gemeten bootreferentie.',
    tableTitle: 'Halen',
    tableHint: 'Onzekere halen staan grijs en tellen niet mee in het gemiddelde. Een ≈ bij het tempo betekent dat het tempo is geschat uit het ritme. Klik op een rij om naar de haal te springen.',
    colNr: 'Haal',
    colTime: 'Catch (s)',
    colSpm: 'Tempo (spm)',
    colStatus: 'Oordeel',
    colUsed: 'In gemiddelde',
    ok: 'ok',
    unsure: 'onzeker',
    yes: 'ja',
    no: '–',
    checks: {
      slideShort: 'slide te kort voor plausibel',
      slideLong: 'slide te lang voor plausibel',
      legsNotExtended: 'benen niet gestrekt bij finish',
      catchTooOpen: 'benen te gestrekt bij catch',
      hipNotMonotonic: 'heup beweegt niet gelijkmatig in de drive',
      anchorMoves: 'voet beweegt in de boot',
      fewMeasurements: 'te weinig romp-metingen',
      legsUncertain: 'voeten onzeker (been onmogelijk in elk kader)',
      path: 'handvatbaan niet bruikbaar',
      hipMean: 'bootreferentie is een benadering'
    },
    licensesTitle: 'Licenties',
    licenses: 'De skeletherkenning gebruikt MediaPipe Tasks Vision 1.2.3 (WebAssembly) en het model Pose Landmarker (heavy) van Google, beide onder de Apache License 2.0 (www.apache.org/licenses/LICENSE-2.0). De bestanden worden van deze website zelf geladen. De analyse zelf is de code van Roei-coach.',
    browserNote: 'Werkt het best op een computer met een recente Chrome, Edge of Firefox. Op een telefoon (recente Chrome op Android) kan het werken, maar het is dan een stuk trager.'
  },
  privacy: {
    seoTitle: 'Privacyverklaring Roei-coach',
    seoDescription: 'Welke gegevens de Roei-coach-app (Android en iPhone) gebruikt (camera, microfoon, locatie, Bluetooth voor een ergometer) en waarom: alles blijft op je toestel.',
    title: 'Privacyverklaring',
    updated: 'Laatst bijgewerkt',
    versionNote: 'Geldt voor Roei-coach versie',
    appliesTo: 'Deze verklaring geldt voor de Android-app (Google Play) en de iPhone-app (Apple App Store en TestFlight).',
    summaryTitle: 'In het kort',
    summary: [
      'Roei-coach heeft geen account, geen advertenties en geen analyse- of trackingdiensten.',
      'Camerabeelden worden op je toestel verwerkt. Video, skeletgegevens, sessies en rapporten worden alleen op je toestel opgeslagen.',
      'De Android-app heeft geen internetmachtiging; de iPhone-app maakt zelf geen netwerkverbindingen (iOS kent zo\'n machtiging niet, daarom blokkeert de app al het netwerkverkeer zelf). Beide sturen niets naar ons of naar derden. Iets verlaat je toestel alleen als jij in het deelmenu kiest om het te delen.',
      'Locatie gebruikt de app alleen terwijl de app open is (voorgrond), nooit op de achtergrond.',
      'Bluetooth gebruikt de app alleen om een ergometer (Concept2 PM5 of WaterRower) te zoeken en te koppelen, als jij die stand kiest. Dat gebeurt op je toestel; er wordt geen locatie uit Bluetooth afgeleid.',
      'Op de pagina "Analyseer een video" van deze website wordt je video alleen in je eigen browser verwerkt. Er wordt niets geüpload en er worden geen cookies gebruikt.'
    ],
    whoTitle: 'Wie is verantwoordelijk?',
    who: 'Roei-coach wordt gemaakt door Jos Pape, roeicoach, als gratis hulpmiddel. Omdat de app geen persoonsgegevens naar ons stuurt, hebben wij geen gegevens van jou die we kunnen inzien, wijzigen of verwijderen.',
    permissionsTitle: 'Machtigingen en waarvoor ze dienen',
    permissionsHead: { permission: 'Machtiging', why: 'Waarvoor', where: 'Waar blijven de gegevens' },
    permissionsIntro: 'Hieronder staat per machtiging wat de Android-app en de iPhone-app doen. Waar het verschilt, staat het erbij.',
    permissions: [
      { name: 'Camera', why: 'Live beeld met skelet en opnemen van video.', where: 'Het beeld wordt op je toestel geanalyseerd. Een opname wordt als video op je toestel bewaard. Android: map Movies/Roei-coach. iPhone: in de eigen opslag van de app en, als je dat toestaat, ook als kopie in je Fotobibliotheek.' },
      { name: 'Microfoon', why: 'Alleen om het geluid mee op te nemen als je een video opneemt. De app analyseert geen geluid. Je mag de machtiging weigeren: de opname heeft dan geen geluid.', where: 'Het geluid zit in de opgenomen video op je toestel. Alleen tijdens het opnemen.' },
      { name: 'Locatie (nauwkeurig en bij benadering)', why: 'Snelheid en splittijd per 500 m tijdens een live-sessie. Alleen terwijl de app open is (voorgrond): de app vraagt op geen van beide toestellen locatie op de achtergrond.', where: 'De gps-punten van een sessie worden met de sessie op je toestel bewaard. Android: de locatie wordt geleverd door Google Play-services op je toestel. iPhone: door iOS (Core Location) op je toestel. De app stuurt hem nergens naartoe.' },
      { name: 'Bluetooth (Apparaten in de buurt)', why: 'Alleen in de Ergometer-stand: zoeken naar en verbinden met een Concept2 PM5 of een WaterRower, om de gegevens van de ergometer (kracht, vermogen, tempo) naast de video te leggen. De app zoekt alleen naar roei-ergometers en gebruikt Bluetooth niet om je locatie te bepalen. Op Android 10 en 11 vraagt Android daarvoor om locatietoestemming; de app leidt daar geen locatie uit af. De iPhone-app gebruikt Bluetooth niet op de achtergrond.', where: 'De berichten van de ergometer worden op je toestel bewaard, in de app-map bij de sessie. Ze worden alleen gedeeld als jij in de app op "Ruwe data delen" tikt.' },
      { name: 'Foto\'s toevoegen (alleen iPhone)', why: 'Na een live-opname voegt de app de video toe aan je Fotobibliotheek, zodat je hem makkelijk kunt delen of terugvinden. De app krijgt alleen toestemming om toe te voegen en leest niets uit je bibliotheek. Weiger je, dan blijft de opname in de app.', where: 'De video komt in Foto\'s op je iPhone; er wordt niets verzonden.' },
      { name: 'Video uit de galerij', why: 'Voor "Opname analyseren" kies je zelf een video via de systeemkiezer van Android of iOS. De app krijgt alleen toegang tot de video die je kiest, niet tot je hele galerij of fotobibliotheek.', where: 'De video wordt op je toestel gelezen en niet gekopieerd naar een server. Op de iPhone maakt de app een kopie van de gekozen video in de eigen opslag, zodat de analyse en de speler hem later kunnen terugvinden; verwijder je de app, dan verdwijnt die kopie.' }
    ],
    dataTitle: 'Welke gegevens ontstaan op je toestel',
    dataItems: [
      'Android: video-opnames van live-sessies (map Movies/Roei-coach) en een begeleidend bestand met de analysegegevens (map Documents/Roei-coach), zichtbaar voor jou in de bestanden van je toestel.',
      'Sessies in een lokale database: verwijzing naar de video, datum, instellingen, gekozen roeier, resultaten per haal en de ruwe meetreeksen van het skelet.',
      'Bij een opname met een ergometer: de ruwe berichten van de ergometer (een gecomprimeerd tekstbestand met tijdstempels) in de app-map bij de sessie, en de daaruit berekende gegevens per haal in de lokale database. Ze verdwijnen als je de sessie verwijdert.',
      'Het PDF-rapport kan stilstaande beelden uit de video bevatten (bij een ergometer-sessie: beelden van de roeier op de momenten van een bevinding). Die beelden worden niet vervaagd en staan alleen in het rapport dat jij zelf deelt.',
      'Exporten (analysevideo en PDF-rapport) worden tijdelijk klaargezet in de cachemap van de app, zodat het deelmenu ze kan aanbieden.',
      'Android: de app maakt geen back-up in de cloud (de Android-back-up is uitgezet). Verwijder je de app, dan verdwijnen de sessies. Video-opnames in Movies/Roei-coach blijven staan tot je ze zelf wist.',
      'iPhone: alles staat in de eigen opslag van de app (niet in Bestanden; een kopie van live-opnames kan, met jouw toestemming, ook in Foto\'s staan): video-opnames van live-sessies, het begeleidende bestand met de analysegegevens, de sessies in een lokale database en, bij een ergometer, de ruwe berichten van de ergometer. Die opslag maakt deel uit van de gewone iOS-back-up van je toestel (iCloud-back-up of een back-up via een computer, als je die zelf hebt aangezet). Die back-up beheert Apple; wij hebben er geen toegang toe. Verwijder je de app, dan verdwijnen de sessies, de video-opnames en de andere bestanden van de app van je iPhone. Een kopie in Foto\'s blijft staan tot je die zelf wist.'
    ],
    onDeviceTitle: 'Pose-herkenning op het toestel',
    onDevice: 'Het skelet wordt herkend door MediaPipe Pose Landmarker van Google (open source, Apache 2.0). Het model zit in de app en draait volledig op je toestel, ook zonder internet (de Android-app heeft de machtigingen voor internet en netwerkstatus niet; de iPhone-app gebruikt het netwerk niet en blokkeert netwerkverkeer zelf). Er worden geen beelden naar Google of anderen gestuurd om te analyseren.',
    sharingTitle: 'Delen',
    sharing: 'Een video, PDF-rapport (dat stilstaande beelden uit de video kan bevatten) of de ruwe gegevens van een ergometer wordt alleen gedeeld als jij op "Delen" tikt en in het deelmenu van Android of iOS (bijvoorbeeld AirDrop, Berichten, Mail of Bestanden) een app of persoon kiest. Vanaf dat moment gelden de regels van die app (bijvoorbeeld WhatsApp). Roei-coach heeft daar geen invloed op.',
    noTrackingTitle: 'Geen tracking, geen advertenties, geen account',
    noTracking: 'De app bevat geen advertentie-, statistiek- of crashrapportage-diensten van derden en geen inlog. Via de app verzamelen wij geen gebruiksgegevens.',
    storesTitle: 'Google Play, Apple App Store en TestFlight',
    stores: 'De Android-app wordt verspreid via Google Play, de iPhone-app via de Apple App Store en TestFlight. Google en Apple verzamelen als beheerder van hun winkel eigen gegevens, zoals je downloads en, als jij dat in je toestel hebt aangezet, crashrapporten die ze met ontwikkelaars delen. Wij krijgen daarvan alleen samengevatte statistieken in de Play Console en App Store Connect. Daarvoor gelden de privacyverklaringen van Google en Apple. Roei-coach zelf verzamelt niets en bevat geen analyse- of advertentiediensten.',
    peopleTitle: 'Mensen in beeld',
    people: 'Je kunt in de app andere mensen filmen. Wees je ervan bewust dat video van herkenbare personen persoonsgegevens zijn. Vraag toestemming aan roeiers (en bij minderjarigen aan ouders) voordat je opnames deelt buiten de club.',
    childrenTitle: 'Kinderen',
    children: 'De app is bedoeld voor coaches. De app verzamelt geen gegevens van kinderen of van wie dan ook.',
    websiteTitle: 'Deze website',
    webAnalyseTitle: 'Video analyseren op de website',
    webAnalyse: 'Op de pagina "Analyseer een video" kies je een videobestand van je eigen computer of telefoon. Dat bestand wordt niet geüpload: je browser leest het lokaal, het skelet en de cijfers worden in je browser berekend (met dezelfde analysecode als de app) en blijven in het geheugen van dat tabblad. Sluit je het tabblad, dan zijn ze weg. Er worden geen cookies of andere opslag in je browser gebruikt, en er wordt geen analyse- of trackingdienst ingeschakeld. De benodigde programmabestanden en het pose-model (MediaPipe van Google, Apache 2.0) worden van deze website zelf geladen, niet van een externe server. Downloadt de bezoeker de resultaten als bestand, dan gebeurt dat alleen na een klik en blijft het bestand op de eigen computer.',
    website: 'Deze website gebruikt geen cookies, geen analysediensten van anderen en geen externe lettertypen of scripts. Alles wordt van onze eigen server geladen. De server houdt technische logs bij om storingen op te sporen. Daaruit maken we ook eenvoudige bezoekcijfers, met een ingekort IP-adres en zonder cookies. De logs worden na ongeveer twee weken verwijderd; de bezoekcijfers bewaren we ruim een jaar.',
    rightsTitle: 'Je rechten en vragen',
    rights: 'Alles staat op je eigen toestel, dus je kunt het zelf inzien en verwijderen: wis een sessie in de app of verwijder de app. Op Android verwijder je daarna ook de bestanden in Movies/Roei-coach en Documents/Roei-coach; op de iPhone verdwijnen met de app ook de video\'s en bestanden van de app (een kopie in Foto\'s wis je zelf in Foto\'s). Heb je een vraag over deze verklaring, neem dan contact op met Jos Pape:',
    contactLabel: 'Contact',
    changesTitle: 'Wijzigingen',
    changes: 'Wijzigt de app zodat er andere gegevens worden gebruikt, dan passen wij deze verklaring aan en noemen we dat bij de update.'
  }
}

export type Strings = typeof nl
