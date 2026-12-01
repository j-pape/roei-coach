// Alle zichtbare teksten van de website, centraal, in het Nederlands.
// Engels komt later: maak i18n/en.ts met dezelfde vorm (`satisfies Strings`) en registreer het in i18n/index.ts.
// Pagina's bevatten geen vaste tekst; alleen sleutels uit dit bestand.

export const nl = {
  site: {
    name: 'Roei-coach',
    tagline: 'Technieksanalyse voor roeicoaches, gratis op je telefoon',
    skip: 'Direct naar de inhoud',
    navLabel: 'Hoofdmenu',
    nav: { home: 'Home', shots: 'Schermafbeeldingen', help: 'Hulp', privacy: 'Privacy' },
    footerLine: 'Roei-coach is gratis, zonder account en zonder advertenties. De analyse gebeurt op je eigen telefoon.',
    footerPrivacy: 'Privacyverklaring',
    footerHelp: 'Hulp en handleiding',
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
      { title: 'Geen advertenties', text: 'En geen tracking of statistieken over wat je doet.' },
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
    ctaLinks: { shots: 'Bekijk de schermafbeeldingen', help: 'Lees hoe je het beste filmt' }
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
  privacy: {
    seoTitle: 'Privacyverklaring Roei-coach',
    seoDescription: 'Welke gegevens de Roei-coach-app gebruikt (camera, microfoon, locatie) en waarom: alles blijft op je toestel.',
    title: 'Privacyverklaring',
    updated: 'Laatst bijgewerkt',
    versionNote: 'Geldt voor Roei-coach versie',
    summaryTitle: 'In het kort',
    summary: [
      'Roei-coach heeft geen account, geen advertenties en geen analyse- of trackingdiensten.',
      'Camerabeelden worden op je toestel verwerkt. Video, skeletgegevens, sessies en rapporten worden alleen op je toestel opgeslagen.',
      'De app heeft geen internetmachtiging en kan dus zelf geen verbinding maken. Ze stuurt niets naar ons of naar derden. Iets verlaat je toestel alleen als jij in het deelmenu kiest om het te delen.',
      'Locatie gebruikt de app alleen terwijl de app open is (voorgrond), nooit op de achtergrond.'
    ],
    whoTitle: 'Wie is verantwoordelijk?',
    who: 'Roei-coach wordt gemaakt door een roeicoach als gratis hulpmiddel. Omdat de app geen persoonsgegevens naar ons stuurt, hebben wij geen gegevens van jou die we kunnen inzien, wijzigen of verwijderen.',
    permissionsTitle: 'Machtigingen en waarvoor ze dienen',
    permissionsHead: { permission: 'Machtiging', why: 'Waarvoor', where: 'Waar blijven de gegevens' },
    permissions: [
      { name: 'Camera', why: 'Live beeld met skelet en opnemen van video.', where: 'Het beeld wordt op je toestel geanalyseerd. Een opname wordt als video op je toestel bewaard (map Movies/Roei-coach).' },
      { name: 'Microfoon', why: 'Alleen om het geluid mee op te nemen als je een video opneemt. De app analyseert geen geluid. Je mag de machtiging weigeren: de opname heeft dan geen geluid.', where: 'Het geluid zit in de opgenomen video op je toestel. Alleen tijdens het opnemen.' },
      { name: 'Locatie (nauwkeurig en bij benadering)', why: 'Snelheid en splittijd per 500 m tijdens een live-sessie. Alleen op de voorgrond: de app vraagt geen achtergrondlocatie.', where: 'De gps-punten van een sessie worden met de sessie op je toestel bewaard. Locatie wordt geleverd door Google Play-services op je toestel; de app stuurt hem nergens naartoe.' },
      { name: 'Video uit de galerij', why: 'Voor "Opname analyseren" kies je zelf een video via de systeemkiezer van Android. De app krijgt alleen toegang tot de video die je kiest, niet tot je hele galerij.', where: 'De video wordt op je toestel gelezen en niet gekopieerd naar een server.' }
    ],
    dataTitle: 'Welke gegevens ontstaan op je toestel',
    dataItems: [
      'Video-opnames van live-sessies (map Movies/Roei-coach) en een begeleidend bestand met de analysegegevens (map Documents/Roei-coach), zichtbaar voor jou in de bestanden van je toestel.',
      'Sessies in een lokale database: verwijzing naar de video, datum, instellingen, gekozen roeier, resultaten per haal en de ruwe meetreeksen van het skelet.',
      'Exporten (analysevideo en PDF-rapport) worden tijdelijk klaargezet in de cachemap van de app, zodat het deelmenu ze kan aanbieden.',
      'De app maakt geen back-up in de cloud (de Android-back-up is uitgezet). Verwijder je de app, dan verdwijnen de sessies. Video-opnames in Movies/Roei-coach blijven staan tot je ze zelf wist.'
    ],
    onDeviceTitle: 'Pose-herkenning op het toestel',
    onDevice: 'Het skelet wordt herkend door MediaPipe Pose Landmarker van Google (open source, Apache 2.0). Het model zit in de app en draait volledig op je toestel, ook zonder internet (de app heeft de Android-machtigingen voor internet en netwerkstatus niet). Er worden geen beelden naar Google of anderen gestuurd om te analyseren.',
    sharingTitle: 'Delen',
    sharing: 'Een video of PDF-rapport wordt alleen gedeeld als jij op "Delen" tikt en in het deelmenu van Android een app of persoon kiest. Vanaf dat moment gelden de regels van die app (bijvoorbeeld WhatsApp). Roei-coach heeft daar geen invloed op.',
    noTrackingTitle: 'Geen tracking, geen advertenties, geen account',
    noTracking: 'De app bevat geen advertentie-, statistiek- of crashrapportage-diensten van derden en geen inlog. Wij verzamelen geen gebruiksgegevens.',
    peopleTitle: 'Mensen in beeld',
    people: 'Je kunt in de app andere mensen filmen. Wees je ervan bewust dat video van herkenbare personen persoonsgegevens zijn. Vraag toestemming aan roeiers (en bij minderjarigen aan ouders) voordat je opnames deelt buiten de club.',
    childrenTitle: 'Kinderen',
    children: 'De app is bedoeld voor coaches. Wij verzamelen geen gegevens van kinderen of van wie dan ook.',
    websiteTitle: 'Deze website',
    website: 'Deze website gebruikt geen cookies, geen analysediensten en geen externe lettertypen of scripts. Alles wordt van onze eigen server geladen. De server houdt de gebruikelijke technische logs bij (zoals IP-adres en tijdstip) om storingen op te sporen; die worden na korte tijd verwijderd.',
    rightsTitle: 'Je rechten en vragen',
    rights: 'Alles staat op je eigen toestel, dus je kunt het zelf inzien en verwijderen: wis een sessie in de app of verwijder de app en de bestanden in Movies/Roei-coach en Documents/Roei-coach. Heb je een vraag over deze verklaring, neem dan contact op:',
    contactLabel: 'Contact',
    // Zichtbare invulplek zolang SITE.contactEmail leeg is. TODO(coach): vul het adres in i18n/site.ts in.
    contactPlaceholder: '[contactadres volgt: nog in te vullen door de coach]',
    changesTitle: 'Wijzigingen',
    changes: 'Wijzigt de app zodat er andere gegevens worden gebruikt, dan passen wij deze verklaring aan en noemen we dat bij de update.'
  }
}

export type Strings = typeof nl
