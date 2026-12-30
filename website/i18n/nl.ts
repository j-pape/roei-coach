// Alle zichtbare teksten van de website, centraal, in het Nederlands.
// Engels komt later: maak i18n/en.ts met dezelfde vorm (`satisfies Strings`) en registreer het in i18n/index.ts.
// Pagina's bevatten geen vaste tekst; alleen sleutels uit dit bestand.

export const nl = {
  site: {
    name: 'Roei-coach',
    tagline: 'Technieksanalyse voor roeicoaches, gratis op je telefoon',
    skip: 'Direct naar de inhoud',
    navLabel: 'Hoofdmenu',
    nav: { home: 'Home', analyse: 'Analyseer een video', video: "Video's", shots: 'Schermafbeeldingen', help: 'Hulp', privacy: 'Privacy' },
    footerLine: 'Roei-coach is gratis, zonder account en zonder advertenties. De analyse gebeurt op je eigen telefoon of, op de pagina Analyseer een video, in je eigen browser.',
    footerPrivacy: 'Privacyverklaring',
    footerHelp: 'Hulp en handleiding',
    footerAnalyse: 'Analyseer een video',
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
