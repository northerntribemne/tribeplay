# Tribe Play

Kućni bioskop: filmovi i serije sa tvog računara ili Android uređaja, na televizoru, laptopu i u browseru. Sve radi u kućnoj mreži, bez naloga i pretplate.

*English: a home media server for Windows and Android, with players for Android TV, Windows and web browsers. The interface is in Montenegrin.*

![Početna na televizoru](slike/tv-pocetna.png)

| | |
|---|---|
| ![Filmovi na TV-u](slike/tv-filmovi.png) Filmovi na TV-u | ![Detalji filma](slike/tv-detalji.png) Detalji filma |
| ![Server na Windowsu](slike/server-filmovi.png) Server na Windowsu | ![Web plejer](slike/web-pocetna.png) Gledanje u browseru |

<sub>Na slikama je probna biblioteka sa slobodnim filmovima [Blender Studija](https://studio.blender.org/films/). Plakati su nacrtani za ove slike.</sub>

## Šta može

- Sam prepoznaje filmove i serije po imenu fajla i skida plakate, opise i glumce sa TMDB-a.
- Pamti dokle si stigao, pa nastaviš na drugom uređaju sa istog servera.
- Titlovi pored filma ili ugrađeni u fajl, sa izborom veličine i izgleda.
- Slika: Original, Popuni i Razvuci, uz uklanjanje crnih traka koje su dio snimka.
- Slanje filmova i serija sa jednog servera na drugi, na primjer na tablet za put.
- Radi i sa televizorima koji podržavaju DLNA.

## Kako se koristi

**Računar je baza, stari telefon je bioskop koji nosiš sa sobom, a gledaš na ekranu koji ti je pri ruci.**

### Računar: ovdje se filmovi skupljaju

Filmove i serije ubaciš u folder na računaru. Tribe Play ih prepozna po imenu, pa doda plakat, opis i glumce. Titl stavi pored filma, pod istim imenom.

### Kod kuće, dok je računar upaljen

Otvoriš Tribe Play na televizoru, izabereš film i gledaš. Isto važi za laptop. Možeš da staneš na TV-u i nastaviš na laptopu, jer računar pamti dokle si stigao.

### Kod kuće, kad je računar ugašen

1. Na stari Android telefon ili tablet instaliraš Tribe Play server.
2. Sa računara mu preko Wi-Fi-ja pošalješ filmove, zajedno sa titlovima. Ono što već ima ne šalje se ponovo, pa se serija samo dopuni.
3. Ostaviš ga na punjaču. Na TV-u ili laptopu izabereš telefon umjesto računara.

U štedljivom režimu telefon spava dok niko ne gleda, a budi se kad ga televizor pozove. Film od 2 do 5 GB znači oko 12 do 30 filmova na 64 GB.

### Na putu

Prije polaska prebaciš na telefon šta želiš da gledaš. Plakati i opisi se tada preuzmu, pa kasnije internet nije potreban.

| Gdje si | Kako gledaš |
|---|---|
| Apartman sa pametnim TV-om | Telefon i TV na isti Wi-Fi. Na Android/Google TV ide aplikacija, a na ostalim u browseru otvoriš `http://ADRESA-TELEFONA:8696/tv`. |
| Hotel | Isto, ako mreža dozvoljava da se uređaji međusobno vide. |
| Hotelska mreža to ne dozvoljava | Uključiš hotspot na drugom telefonu ili poneseš mali ruter, pa na njega povežeš server i TV. |
| TV bez pametnih funkcija | Laptop povežeš HDMI kablom, a film ide sa telefona. |
| Vikendica, brod, kamp | Hotspot i laptop ili tablet. Film ne troši mobilni internet. |
| Kod prijatelja | Telefon na njihov Wi-Fi i gledate na njihovom TV-u. |

Mreže se razlikuju, zato vezu preko hotspota isprobaj kod kuće prije puta.

Kad se vratiš, odgledano obrišeš sa telefona i pošalješ nove filmove. Original ostaje na računaru.

### Dobro je znati

- **Svaki server pamti za sebe.** Ako pola filma pogledaš sa računara, telefon ne zna dokle si stigao.
- **Browser na TV-u ne pušta svaki fajl.** Najsigurnije su aplikacije za TV i laptop.
- **Na tuđoj mreži uključi „Samo odobreni uređaji”.** Inače tvoje filmove može da vidi svako na njoj.

## Šta mi treba?

Programi su na stranici [Releases](../../releases/latest).

| Uređaj | Fajl |
|---|---|
| Windows računar na kojem su filmovi (server i plejer) | `TribePlay-Server-Windows` |
| Windows laptop, samo za gledanje | `TribePlay-Plejer-Windows` |
| Android TV ili Google TV, Android 8 i noviji | `TribePlay-TV` |
| Android telefon ili tablet kao server, Android 6 i noviji | `TribePlay-Server-Android` |
| Drugi televizori i telefoni (LG, Hisense, Samsung…) | ništa, otvori `http://ADRESA-SERVERA:8696/tv` u browseru |

Potreban je jedan server i bar jedan uređaj za gledanje, svi u istoj mreži. Android aplikacija za telefon je server; za gledanje na telefonu koristi browser.

## Kako se počinje

1. Instaliraj server i dodaj foldere sa filmovima i serijama.
2. U podešavanjima unesi svoj besplatni [TMDB](https://www.themoviedb.org/settings/api) ključ, za plakate, opise i glumce. Ključ sa [omdbapi.com](https://www.omdbapi.com/apikey.aspx) nije obavezan i dodaje IMDb ocjene.
3. Instaliraj aplikaciju na TV ili laptop. Server u mreži nalazi sama; ako ga ne nađe, upiši njegovu IP adresu.

## Česta pitanja

**Windows kaže da je izdavač nepoznat.** Instaleri nisu digitalno potpisani. Uporedi fajl sa `SHA256.txt` iz istog izdanja, pa izaberi *More info → Run anyway*.

**Android ne da instalaciju.** Aplikacije nisu u Play prodavnici. U podešavanjima dozvoli instalaciju iz programa kojim otvaraš APK.

**Mogu li da gledam preko interneta?** Ne, server radi samo u lokalnoj mreži. Za put prebaci filmove na telefon ili tablet. Ne otvaraj port 8696 prema internetu.

**Ko vidi moj server?** Svi u kućnoj mreži, dok u podešavanjima ne uključiš „Samo odobreni uređaji”.

**Deinstaliram server na Androidu, šta biva sa filmovima?** Filmovi koje je aplikacija sačuvala u svom folderu brišu se zajedno sa njom. Prvo ih prebaci na drugo mjesto. Za novu verziju samo instaliraj APK preko stare.

## Pravljenje iz koda

Treba Windows, JDK 17, Android SDK i 64-bitni [VLC](https://www.videolan.org/vlc/).

```powershell
.\pripremi-vlc.ps1      # jednom: uzima VLC biblioteke iz instaliranog VLC-a
.\napravi-izdanje.ps1   # testovi, sva četiri programa i SHA256.txt u _izdanje
```

Putanju do Android SDK-a upiši u `local.properties` (`sdk.dir=...`). Verzija je na jednom mjestu, u `gradle.properties`.

APK se potpisuje razvojnim ključem računara na kojem je napravljen, pa se APK koji sam napraviš ne može instalirati preko onog iz izdanja.

| Modul | Sadržaj |
|---|---|
| `api` | podaci koje razmjenjuju server i plejeri |
| `core` | server: biblioteka, TMDB, strimovanje, DLNA, web plejer |
| `desktop` | Windows server |
| `player` | plejer na VLC-u, zajednički za `desktop` i `viewer` |
| `viewer` | Tribe Play Plejer |
| `tv` | Android TV aplikacija |
| `phone` | Android server |

## Licenca

[GPL-3.0](LICENSE). Program koristi [VLC](https://www.videolan.org/) i [vlcj](https://github.com/caprica/vlcj) na Windowsu, a [Media3](https://github.com/androidx/media) i Jellyfin FFmpeg dekoder na TV-u.

Podatke o filmovima obezbjeđuje TMDB. Ovaj proizvod koristi TMDB API, ali ga TMDB ne podržava niti potvrđuje.
