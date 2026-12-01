# Uitleg: bewegen de benen echt nog aan het eind van de drive?

Voor de coach. Alle beelden zijn J06 (dubbeltwee, slagroeier), haal 10, de meest gemiddelde van de 5 gekozen halen. Gezichten zijn onscherp gemaakt. **T** = romplengte (schouder tot heup, hier ca. 60 beeldpunten), **T/s** = romplengtes per seconde.

## Wat wij meten
De beenbijdrage is *hoe snel de afstand tussen de heup en het voetenbord verandert*. Het voetenbord is een vast punt in de boot (schatting uit de enkel). Gestrekte benen betekenen dat die afstand niet meer groeit; dan hoort de beensnelheid rond 0 T/s te zijn. In het rapport staat voor de benen in de tweede helft van de drive (60-100%) nog ca. 1,0 T/s (docs: 0,97); over 70-100% is dat 0,84 en over 80-100% 0,57 T/s.

## De haal als grafiek
![haal](uitleg-benen-einde-haal/haal-grafiek.png)

In de laatste 20% van de drive (oranje) loopt de afstand heup-voetenbord (B) nog gewoon door: 1,5 T/s (5 halen: 1,4-1,7). De snelheid zakt pas **na** de finish-markering naar 0. De rechte lijn heup-enkel (oranje gestippeld in B) is daarentegen vanaf ca. 70% van de drive vlak, en de kniehoek (D) zit dan op 165-177 graden (gestrekt). Let ook op: de gemeten afstand komt op 2,0-2,1 T, terwijl een been niet langer dan ca. 1,6-1,7 T kan zijn.

## De beeldjes
![beeldjes](uitleg-benen-einde-haal/haal-beeldjes.png)

De uitsnede loopt mee met de boot: de dollen en het voetenbord staan in alle vier de beelden op dezelfde plek. De oranje lijn is wat wij meten (heup tot voetenbord), de lichtblauwe lijn is het been zoals het skelet het ziet. Tussen 70% en de finish zie je de heup (oranje punt) nog ca. 0,3 T naar achteren schuiven terwijl het been recht blijft.

## Diagnose
Gemeten op alle 5 halen, van 70% van de drive tot de finish:

| | afstand heup-voetenbord | rechte lijn heup-enkel | kniehoek |
|---|---|---|---|
| verandering | +0,30 tot +0,39 T | -0,02 tot -0,29 T (nergens groter) | 156-173 naar 165-177 graden |

De benen worden dus niet langer: de "beenbeweging" is de heup die ten opzichte van het meetpunt blijft schuiven. In het beeld bewegen heup, knie en enkel-punt samen 0,3-0,6 T naar achteren in het bootkader, terwijl de voet in werkelijkheid vastzit aan het voetenbord. Dat wijst op een **meetartefact**: de enkel-markering schuift mee met de heup, of het bootkader loopt een beetje mee, of de heup-markering glijdt over het bekken als de romp naar achteren zwaait (romp van +15 naar -8 graden). Welke van de drie het is, kunnen we met deze beelden niet scheiden. **Eerlijk oordeel: ca. 70% zeker dat het grootste deel geen echte beenstrekking is; 30% dat een deel toch echte (late) beenbeweging of heupslide is.** Eén clip, gelijkblijvend over de 5 halen; J03 en J07 zijn niet beoordeeld.

## Vraag aan de coach
Wij meten de benen als "heup t.o.v. voetenbord". Aan het eind van de drive zien we daar nog beweging (ca. 1,5 T/s tot de finish), maar op de beelden zijn de benen dan recht en schuift vooral de heup. Wat moeten we tonen?

- **A. Laten zoals het is.** De benen houden hun 53% aandeel; benen < rug < armen blijft kloppen. Risico: je ziet beenwerk dat er niet is.
- **B. Beweging na X% van de drive (ca. 70%) als ruis zien en tonen als "benen gestrekt".** Dat deel (ca. een vijfde van het been-aandeel) gaat naar de rug: ongeveer benen 43 / rug 39 / armen 18% (nu 53 / 29 / 18). De rug komt dan tegen de bovengrens van de literatuur (20-40%) aan.
- **C. Benen alleen rapporteren tot ze maximaal gestrekt zijn** (waar de rechte lijn heup-enkel stopt met groeien) en daarna "n.v.t.". Aandelen worden dan alleen over dat stuk berekend; benen komen op ca. 40-45% (iets onder de literatuur), de rug blijft ongeveer 29%.
- Bij alle opties blijft de volgorde (benen eerst, rug in het midden, armen laatst) gelijk: de pieken liggen op ca. 10-19%, 46-52% en 69-87% van de drive.

*Aandelen bij B en C zijn een schatting uit de gemiddelde 5 halen, niet opnieuw door de app gerekend.*

## Besluit coach: optie C, uitgewerkt als B-toewijzing
De coach koos **C**: de benen alleen rapporteren tot ze maximaal gestrekt zijn (waar de rechte lijn heup-enkel stopt met groeien), daarna "n.v.t.". Zo is het uitgewerkt (v0.6.1):

- **Strekmoment:** het eerste moment in de drive waarop de gladgestreken rechte afstand heup-enkel binnen 0,05 T van zijn maximum komt (5-beeldengemiddelde; zonder betrouwbare enkel blijft de beenmeting zoals ze was, met ≈). Op J06 is dat gemiddeld op **53% van de drive** (40-62% per haal); J07 coach 84%; J03 is niet vast te stellen (de enkel geeft been-afstanden boven 1,8 T).
- **Na het strekmoment:** de beensnelheid is 0 (n.v.t.). De beweging die daarbij wegvalt wijzen we **niet** aan de rug toe: we weten niet of het een heup-artefact is of een drift van het hele lichaam in het bootkader. Ze staat in de grafieken als dun grijs vlak "niet toegewezen" (J06: 22% van de handvatverplaatsing; J07 coach 1%) en telt niet mee in de aandelen. Het handvat, de keerpunten en de haallengte veranderen niet.
- **Aandelen** (benen tot het strekmoment, rug, armen; samen 100%): J06 **39 / 38 / 23%** (was 53 / 29 / 18), J07 coach 48 / 24 / 28% (was 49 / 23 / 28), J03 ongewijzigd 51 / 30 / 19% (enkel onbetrouwbaar, terugval met ≈).
- **Waarom de rug op 38% uitkomt en niet op ca. 29%:** in de schatting hierboven bleef de rug op ca. 29% *van de oorspronkelijke handvatverplaatsing*. De aandelen worden nu over benen (tot het strekmoment) + rug + armen op 100% gezet; het totaal is kleiner geworden doordat het late beenwerk niet meer meetelt, dus de rug en de armen krijgen een groter deel (rug in absolute verplaatsing is gelijk gebleven). Rekenen we het niet-toegewezen deel als vierde aandeel mee, dan is het beeld: benen 31 / rug 29 / armen 17 / niet toegewezen 22%. De benen komen op 39% net onder de literatuurgrens van 40% (waarschuwing in de plausibiliteitstoets); de ranges zijn niet aangepast.
- Nieuw kental: "benen gestrekt op X% van de haal" (≈, indicatief).

