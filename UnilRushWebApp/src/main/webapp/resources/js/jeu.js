// jeu de la page Jouer : aller du M1 à Internef avant 8h15
// le perso court tout seul, on saute avec espace
// on parle au serveur avec les remoteCommand de Play.xhtml (jourReussi, obstacleTouche, enRetard, tombe)

const canvas = document.getElementById("jeu");
const ctx = canvas.getContext("2d");

const LARGEUR = canvas.width;
const HAUTEUR = canvas.height;
const SOL = 224;              // y du sol
const LONGUEUR = 3000;        // distance jusqu'à Internef
const POSITION_JOUEUR = 90;   // le perso reste toujours là à l'écran

// les états : attente, pret, course, serveur (on attend la réponse) et fini
let etat = "attente";
let texteFin = "";

// infos du jour
let jour = 1;
let tempsLimite = 15;
let nbObstacles = 4;
let vitesse = 240;          // px par seconde
let meteo = "CLEAR";        // juste pour le décor

// le perso
let distance = 0;
let joueurY = SOL;
let vitesseY = 0;
let auSol = true;
let sonne = 0;            // temps où il est sonné après un obstacle
let tempsRestant = 0;
let pas = 0;              // pour animer les jambes

let obstacles = [];
let gouttes = [];
let eclair = 0;
let dernierTemps = 0;


// ---- lire les infos de la page ----

function lireTexte(id) {
    return document.getElementById(id).textContent.trim();
}

function lireInfos() {
    jour = parseInt(lireTexte("infoJour"));
    if (isNaN(jour)) {
        jour = 1;
    }
    meteo = lireTexte("infoMeteo");
    if (meteo == "") {
        meteo = "CLEAR";
    }

    // ça vient du domaine (Run)
    tempsLimite = parseInt(lireTexte("infoTemps"));
    if (isNaN(tempsLimite)) {
        tempsLimite = 15;
    }
    nbObstacles = parseInt(lireTexte("infoObstacles"));
    if (isNaN(nbObstacles)) {
        nbObstacles = 4;
    }
    vitesse = parseInt(lireTexte("infoVitesse"));
    if (isNaN(vitesse)) {
        vitesse = 240;
    }
}


// ---- préparer un jour ----

// motifs d'obstacles (bloc1 = 1 bloc, bloc2 = 2 blocs)
const MOTIFS_FACILES = [
    ["banc"],
    ["bloc1"],
    ["cone"],
    ["trou"],
    ["poubelle"],
    ["banc", "bloc1"],
    ["cone", "cone"],
    ["cone", "banc"],
    ["trou", "cone"]
];
const MOTIFS_DURS = [
    ["bloc1", "bloc2"],
    ["banc", "bloc2"],
    ["bloc2"],
    ["banc", "banc"],
    ["trou"],
    ["trou", "bloc1"],
    ["poubelle"],
    ["poubelle", "banc"],
    ["cone", "trou"],
    ["bloc2", "trou"]
];

function preparerJournee() {
    lireInfos();
    distance = 0;
    joueurY = SOL;
    vitesseY = 0;
    auSol = true;
    sonne = 0;
    tempsRestant = tempsLimite;

    // motifs au hasard, les faciles au début et les durs à la fin
    let suite = [];
    while (suite.length < nbObstacles) {
        let motifs = MOTIFS_FACILES;
        if (suite.length >= nbObstacles / 2) {
            motifs = MOTIFS_DURS;
        }
        let motif = motifs[Math.floor(Math.random() * motifs.length)];
        for (let k = 0; k < motif.length && suite.length < nbObstacles; k++) {
            suite.push(motif[k]);
        }
    }

    // l'escalier au milieu et rien juste après
    let milieu = Math.floor(nbObstacles / 2);
    suite[milieu] = "escalier";
    if (milieu + 1 < suite.length) {
        suite[milieu + 1] = "pause";
    }

    // on place les obstacles avec le même écart entre 450 et 2650
    obstacles = [];
    let place = 2200 / nbObstacles;
    for (let i = 0; i < suite.length; i++) {
        let type = suite[i];
        let nbBlocs = 0;
        if (type == "bloc1") {
            type = "blocs";
            nbBlocs = 1;
        }
        if (type == "bloc2") {
            type = "blocs";
            nbBlocs = 2;
        }
        if (type != "pause") {
            obstacles.push({ x: 450 + i * place, type: type, nbBlocs: nbBlocs, touche: false });
        }
    }

    creerMeteo();
}

function nomMeteo() {
    if (meteo == "CLOUDY") {
        return "Nuageux";
    }
    if (meteo == "RAIN") {
        return "Pluie";
    }
    if (meteo == "SNOW") {
        return "Neige";
    }
    if (meteo == "STORM") {
        return "Orage";
    }
    return "Soleil";
}

// pluie ou neige (décor)
function creerMeteo() {
    gouttes = [];
    let nb = 0;
    if (meteo == "RAIN" || meteo == "STORM") {
        nb = 90;
    }
    if (meteo == "SNOW") {
        nb = 70;
    }
    for (let i = 0; i < nb; i++) {
        gouttes.push({ x: Math.random() * LARGEUR, y: Math.random() * HAUTEUR });
    }
}


// ---- appelées par la page ----

// quand on clique sur un bouton on arrête le jeu direct
function arreterJeu() {
    etat = "serveur";
}

// après nouvelle partie ou abandonner
function nouvellePartie() {
    if (document.activeElement) {
        document.activeElement.blur();   // sinon espace reclique sur le bouton
    }
    if (lireTexte("infoStatut") == "IN_PROGRESS") {
        preparerJournee();
        etat = "pret";
    } else {
        finDePartie();     // pas de partie (souci serveur)
    }
}

// après jourReussi
function apresJourReussi() {
    if (lireTexte("infoStatut") == "IN_PROGRESS") {
        preparerJournee();
        etat = "pret";
    } else {
        finDePartie();
    }
}

// après obstacleTouche
function apresObstacle() {
    if (lireTexte("infoStatut") == "IN_PROGRESS") {
        etat = "course";
    } else {
        finDePartie();     // 3e avertissement ou souci serveur
    }
}

function finDePartie() {
    etat = "fini";
    let statut = lireTexte("infoStatut");
    let cause = lireTexte("infoCause");
    if (statut == "") {
        texteFin = "La partie n'existe plus sur le serveur";
    } else if (statut == "ABANDONED") {
        texteFin = "Partie abandonnée";
    } else if (cause == "LATE") {
        texteFin = "En retard ! Le cours a commencé à 08:15.";
    } else if (cause == "EXPELLED") {
        texteFin = "Renvoyé : 3 avertissements !";
    } else if (cause == "FELL") {
        texteFin = "Tombé dans un trou : game over !";
    } else {
        texteFin = "Partie terminée";
    }
}


// ---- clavier ----

document.addEventListener("keydown", function (e) {
    let joue = (etat == "pret" || etat == "course" || etat == "serveur");
    if (joue && e.code == "Space") {
        e.preventDefault();     // sinon la page descend
    }
    if (e.code == "Space") {
        if (etat == "pret") {
            etat = "course";
        } else if (etat == "course" && auSol && sonne <= 0) {
            vitesseY = -480;
            auSol = false;
        }
    }
});

document.addEventListener("keyup", function (e) {
    let joue = (etat == "pret" || etat == "course" || etat == "serveur");
    if (joue && e.code == "Space") {
        e.preventDefault();
    }
});


// ---- boucle du jeu ----

function boucle(temps) {
    let dt = (temps - dernierTemps) / 1000;
    dernierTemps = temps;
    if (dt > 0.05) {
        dt = 0.05;      // si l'onglet était caché
    }
    if (etat == "course") {
        mettreAJour(dt);
    }
    animerMeteo(dt);
    dessiner();
    requestAnimationFrame(boucle);
}

function mettreAJour(dt) {
    // le chrono
    tempsRestant = tempsRestant - dt;
    if (tempsRestant <= 0) {
        tempsRestant = 0;
        etat = "serveur";
        enRetard();
        return;
    }

    // il court tout seul
    let v = vitesse;
    if (sonne > 0) {
        sonne = sonne - dt;     // sonné, il bouge plus
        v = 0;
    }
    // on avance sauf si un bloc est plus haut que les pieds
    let nouvelleDistance = distance + v * dt;
    if (hauteurSol(nouvelleDistance) > SOL - joueurY) {
        nouvelleDistance = distance;
    }
    pas = pas + (nouvelleDistance - distance);
    distance = nouvelleDistance;

    // saut et chute
    let sol = SOL - hauteurSol(distance);
    if (auSol && joueurY < sol) {
        auSol = false;          // plus rien sous les pieds, il tombe
    }
    if (!auSol) {
        vitesseY = vitesseY + 1500 * dt;
        joueurY = joueurY + vitesseY * dt;
        if (joueurY >= sol) {
            joueurY = sol;
            vitesseY = 0;
            auSol = true;
        }
    }

    // tombé dans un trou = game over
    if (joueurY > HAUTEUR + 60) {
        etat = "serveur";
        tombe();
        return;
    }

    // banc, cône ou poubelle touché = avertissement (les blocs on peut monter dessus)
    for (let i = 0; i < obstacles.length; i++) {
        let o = obstacles[i];
        let dedans = false;
        if (o.type == "banc") {
            dedans = touche(o.x, 50, 22);
        }
        if (o.type == "cone") {
            dedans = touche(o.x, 20, 24);
        }
        if (o.type == "poubelle") {
            dedans = touche(o.x, 24, 32);
        }
        if (!o.touche && dedans) {
            o.touche = true;
            sonne = 1.3;
            etat = "serveur";
            obstacleTouche();
            return;
        }
    }

    // arrivé à Internef
    if (distance >= LONGUEUR) {
        etat = "serveur";
        jourReussi();
    }
}

// est-ce qu'il touche un objet
function touche(objetX, largeur, hauteur) {
    let gauche = distance - 10;
    let droite = distance + 10;
    if (droite > objetX && gauche < objetX + largeur && joueurY > SOL - hauteur) {
        return true;
    }
    return false;
}

// hauteur du sol à cet endroit (0 = la rue, -1000 = un trou)
function hauteurSol(d) {
    let hauteur = 0;
    for (let i = 0; i < obstacles.length; i++) {
        let o = obstacles[i];
        if (o.type == "trou" && d > o.x + 6 && d < o.x + 42) {
            return -1000;
        }
        if (o.type == "blocs") {
            if (d + 10 > o.x && d - 10 < o.x + 24 && o.nbBlocs * 24 > hauteur) {
                hauteur = o.nbBlocs * 24;
            }
        }
        if (o.type == "escalier") {
            for (let c = 0; c < ESCALIER.length; c++) {
                let colonneX = o.x + c * 24;
                if (d + 10 > colonneX && d - 10 < colonneX + 24 && ESCALIER[c] * 24 > hauteur) {
                    hauteur = ESCALIER[c] * 24;
                }
            }
        }
    }
    return hauteur;
}

function animerMeteo(dt) {
    for (let i = 0; i < gouttes.length; i++) {
        let g = gouttes[i];
        if (meteo == "SNOW") {
            g.y = g.y + 40 * dt;
            g.x = g.x - 15 * dt;
        } else {
            g.y = g.y + 420 * dt;
            g.x = g.x - 80 * dt;
        }
        if (g.y > HAUTEUR) {
            g.y = -10;
            g.x = Math.random() * (LARGEUR + 100);
        }
    }
    if (meteo == "STORM" && Math.random() < 0.003) {
        eclair = 0.25;
    }
    if (eclair > 0) {
        eclair = eclair - dt;
    }
}


// ---- dessin (pixel art) ----

// taille d'un carré
const P = 4;
// contour noir
const CONTOUR = "#14141a";
const EPAISSEUR = 3;      // en pixels

// contour noir autour d'un rectangle (à faire avant la couleur)
function contour(x, y, largeur, hauteur) {
    ctx.fillStyle = CONTOUR;
    ctx.fillRect(x - EPAISSEUR, y - EPAISSEUR, largeur + 2 * EPAISSEUR, hauteur + 2 * EPAISSEUR);
}

function arrondir(v) {
    return Math.round(v / P) * P;
}

// les dessins sont en texte : 1 lettre = 1 carré, "." = vide
const COULEURS = {
    h: "#3a2416",   // cheveux
    p: "#ffcc99",   // peau
    e: "#1d1d1d",   // oeil
    b: "#ff3b3b",   // t-shirt
    s: "#ffd23f",   // sac
    j: "#2f6bff",   // jean
    k: "#1b3f9e",   // jean plus foncé
    c: "#f5f5f5",   // baskets
    m: "#d07a35",   // banc
    n: "#8a4a1a",   // banc foncé
    f: "#3d3d3d",   // pieds du banc
    r: "#e8672a",   // briques
    o: "#7d2c0d",   // joints
    w: "#f2f1ea",   // béton clair
    g: "#cfcdc4",   // béton
    q: "#93918a",   // béton foncé
    a: "#ff7b00",   // cône
    i: "#ffffff",   // cône blanc
    u: "#2fae4f",   // poubelle
    l: "#62d27f",   // poubelle clair
    d: "#1b6a33",   // couvercle
    v: "#2fb54d",   // sapin
    t: "#8a5a2e",   // tronc
    y: "#ffe14d"    // soleil
};

// le perso : le corps puis les jambes
const CORPS = [
    "..hhhh..",
    ".hhhhhh.",
    ".hhppep.",
    ".hppppp.",
    "..pppp..",
    "sbbbbbb.",
    "sbbbbbbp",
    "sbbbbbb.",
    "sbbbbbb.",
    "..bbbb.."
];
const JAMBES_DEBOUT = [
    "..jjjj..",
    "..kkjj..",
    "..kkjj..",
    "..cccc.."
];
// pas 1
const JAMBES_A = [
    "..jjjj..",
    "..kk.jj.",
    ".kk...jj",
    ".cc...cc"
];
// pas 2
const JAMBES_B = [
    "..jjjj..",
    "..jj.kk.",
    ".jj...kk",
    ".cc...cc"
];
const BANC = [
    "mmmmmmmmmmmmm",
    "nnnnnnnnnnnnn",
    ".f.........f.",
    ".f.........f.",
    ".f.........f.",
    ".f.........f."
];
// bloc en briques (24x24)
const BLOC = [
    "rrrrro",
    "rrrrro",
    "oooooo",
    "rrorrr",
    "rrorrr",
    "oooooo"
];
// cône
const CONE = [
    "..a..",
    "..i..",
    ".aaa.",
    ".iii.",
    "aaaaa",
    "aaaaa"
];
// poubelle
const POUBELLE = [
    ".dddd.",
    "dddddd",
    "uluuuu",
    "uluuuu",
    "uluuuu",
    "uluuuu",
    "uluuuu",
    ".uuuu."
];
// bloc de béton pour l'escalier
const BETON = [
    "wwwwwq",
    "wggggq",
    "wggggq",
    "wggggq",
    "wggggq",
    "qqqqqq"
];
// nb de blocs par colonne de l'escalier
const ESCALIER = [1, 2, 3, 2, 1];
// sapin
const SAPIN = [
    "......v......",
    ".....vvv.....",
    "....vvvvv....",
    "...vvvvvvv...",
    ".....vvv.....",
    "....vvvvv....",
    "...vvvvvvv...",
    "..vvvvvvvvv..",
    "....vvvvv....",
    "...vvvvvvv...",
    "..vvvvvvvvv..",
    ".vvvvvvvvvvv.",
    "...vvvvvvv...",
    "..vvvvvvvvv..",
    ".vvvvvvvvvvv.",
    "vvvvvvvvvvvvv",
    ".....ttt.....",
    ".....ttt.....",
    ".....ttt....."
];
const SOLEIL = [
    "..yyy..",
    ".yyyyy.",
    "yyyyyyy",
    "yyyyyyy",
    "yyyyyyy",
    ".yyyyy.",
    "..yyy.."
];

// d'abord le contour puis les couleurs
function dessinerSprite(sprite, x, y) {
    dessinerContour(sprite, x, y);
    dessinerCouleurs(sprite, x, y);
}

// contour noir
function dessinerContour(sprite, x, y) {
    x = arrondir(x);
    y = arrondir(y);
    for (let ligne = 0; ligne < sprite.length; ligne++) {
        for (let col = 0; col < sprite[ligne].length; col++) {
            if (sprite[ligne][col] != ".") {
                contour(x + col * P, y + ligne * P, P, P);
            }
        }
    }
}

// couleurs
function dessinerCouleurs(sprite, x, y) {
    x = arrondir(x);
    y = arrondir(y);
    for (let ligne = 0; ligne < sprite.length; ligne++) {
        for (let col = 0; col < sprite[ligne].length; col++) {
            let c = sprite[ligne][col];
            if (c != ".") {
                ctx.fillStyle = COULEURS[c];
                ctx.fillRect(x + col * P, y + ligne * P, P, P);
            }
        }
    }
}

// position à l'écran
function ecranX(x) {
    return x - distance + POSITION_JOUEUR;
}

function dessiner() {
    dessinerCiel();
    dessinerDecor();
    dessinerSol();
    dessinerMetro();
    dessinerInternef();
    dessinerObstacles();
    dessinerJoueur();
    dessinerMeteo();
    dessinerInfos();
    dessinerMessage();
}

function dessinerCiel() {
    // ciel en 4 bandes selon la météo
    let bandes = ["#2b74e0", "#3f8ae9", "#58a2f1", "#7dbaf7"];
    if (meteo == "CLOUDY") {
        bandes = ["#6f87a3", "#7f96b0", "#90a6bd", "#a3b6ca"];
    }
    if (meteo == "RAIN") {
        bandes = ["#4b5a6e", "#58687c", "#66778a", "#768799"];
    }
    if (meteo == "SNOW") {
        bandes = ["#9fb0c2", "#adbccc", "#bcc9d6", "#cbd5e0"];
    }
    if (meteo == "STORM") {
        bandes = ["#232a38", "#2d3545", "#384152", "#444e60"];
    }
    for (let i = 0; i < 4; i++) {
        ctx.fillStyle = bandes[i];
        ctx.fillRect(0, i * 56, LARGEUR, 56);
    }

    if (meteo == "CLEAR") {
        dessinerSprite(SOLEIL, LARGEUR - 96, 44);
    } else {
        ctx.fillStyle = "rgba(255, 255, 255, 0.7)";
        if (meteo == "RAIN" || meteo == "STORM") {
            ctx.fillStyle = "rgba(190, 195, 205, 0.9)";
        }
        let decalage = (distance * 0.1) % 170;
        for (let i = 0; i < 5; i++) {
            nuage(i * 170 - decalage, 52 + (i % 2) * 24);
        }
    }
}

function nuage(x, y) {
    // nuage
    x = arrondir(x);
    ctx.fillRect(x + 12, y, 24, P);
    ctx.fillRect(x + 4, y + P, 44, P);
    ctx.fillRect(x, y + 2 * P, 52, 2 * P);
}

function dessinerDecor() {
    // bâtiments au fond
    let couleurMur = "#8b9fbb";
    let couleurFenetre = "#cfe0f7";
    if (meteo == "STORM") {
        couleurMur = "#4b5569";
        couleurFenetre = "#69758c";
    }
    let decalage = (distance * 0.3) % 480;
    for (let i = 0; i < 7; i++) {
        let h = 80 + (i % 3) * 20;
        let x = arrondir(i * 160 - decalage);
        ctx.fillStyle = couleurMur;
        ctx.fillRect(x, SOL - h, 112, h);
        ctx.fillStyle = couleurFenetre;
        for (let y = SOL - h + 12; y < SOL - 16; y = y + 20) {
            for (let col = 0; col < 6; col++) {
                ctx.fillRect(x + 12 + col * 16, y, 8, 8);
            }
        }
    }
    // sapins
    decalage = (distance * 0.6) % 220;
    for (let i = 0; i < 4; i++) {
        let x = i * 220 - decalage + 60;
        dessinerSprite(SAPIN, x - 26, SOL - 76);
    }
}

function dessinerSol() {
    ctx.fillStyle = "#9497b0";
    if (meteo == "SNOW") {
        ctx.fillStyle = "#e9eef3";
    }
    ctx.fillRect(0, SOL, LARGEUR, HAUTEUR - SOL);
    // bord du trottoir
    ctx.fillStyle = "#e6e6f0";
    ctx.fillRect(0, SOL, LARGEUR, P);
    ctx.fillStyle = CONTOUR;
    ctx.fillRect(0, SOL, LARGEUR, EPAISSEUR);
    // joints des pavés
    ctx.fillStyle = "rgba(0, 0, 0, 0.25)";
    let decalage = distance % 40;
    for (let x = -decalage; x < LARGEUR; x = x + 40) {
        ctx.fillRect(arrondir(x), SOL + 3 * P, P, HAUTEUR - SOL - 3 * P);
    }
}

function dessinerMetro() {
    // le M1 au départ
    let x = arrondir(ecranX(-140));
    if (x < -140) {
        return;      // plus visible
    }
    let y = SOL - 64;
    // contours
    contour(x + 4, y, 120, 8);
    contour(x, y + 8, 128, 44);
    contour(x + 4, y + 52, 120, 4);
    contour(x + 12, y + 56, 16, 8);
    contour(x + 100, y + 56, 16, 8);
    // caisse
    ctx.fillStyle = "#f2f4f7";
    ctx.fillRect(x, y + 8, 128, 44);
    // parties bleues
    ctx.fillStyle = "#3949c4";
    ctx.fillRect(x + 4, y, 120, 8);
    ctx.fillRect(x, y + 36, 128, 4);
    ctx.fillRect(x + 48, y + 12, 20, 40);
    // fenêtres
    ctx.fillStyle = "#8fd3ff";
    ctx.fillRect(x + 8, y + 12, 32, 16);
    ctx.fillRect(x + 52, y + 16, 12, 16);
    ctx.fillRect(x + 76, y + 12, 24, 16);
    ctx.fillRect(x + 108, y + 12, 16, 20);
    // plaque M1
    ctx.fillStyle = "#3949c4";
    ctx.fillRect(x + 96, y + 36, 28, 16);
    ctx.fillStyle = "white";
    ctx.font = "bold 12px Segoe UI, sans-serif";
    ctx.fillText("M1", x + 101, y + 49);
    // roues
    ctx.fillStyle = "#333333";
    ctx.fillRect(x + 4, y + 52, 120, 4);
    ctx.fillRect(x + 12, y + 56, 16, 8);
    ctx.fillRect(x + 100, y + 56, 16, 8);
}

function dessinerInternef() {
    let x = arrondir(ecranX(LONGUEUR - 30));
    if (x > LARGEUR) {
        return;      // pas encore visible
    }
    // la tour
    contour(x + 100, SOL - 188, 200, 188);
    ctx.fillStyle = "#7a7268";
    ctx.fillRect(x + 100, SOL - 188, 200, 188);
    // fenêtres des étages
    ctx.fillStyle = "#bfe3ff";
    for (let ligne = 0; ligne < 5; ligne++) {
        for (let col = 0; col < 12; col++) {
            ctx.fillRect(x + 108 + col * 16, SOL - 180 + ligne * 20, 12, 8);
        }
    }
    // corniche
    ctx.fillStyle = "#57534c";
    ctx.fillRect(x + 96, SOL - 88, 208, 4);
    // panneau et entrée
    ctx.fillStyle = "#2b2b2b";
    ctx.fillRect(x + 104, SOL - 80, 88, 24);
    ctx.fillStyle = "white";
    ctx.font = "bold 16px Segoe UI, sans-serif";
    ctx.fillText("Internef", x + 116, SOL - 62);
    ctx.fillStyle = "#3a3a3a";
    ctx.fillRect(x + 120, SOL - 48, 52, 48);
    ctx.fillStyle = "#8fd3ff";
    ctx.fillRect(x + 124, SOL - 44, 20, 44);
    ctx.fillRect(x + 148, SOL - 44, 20, 44);
    // vitres du hall
    ctx.fillStyle = "#bfe3ff";
    ctx.fillRect(x + 204, SOL - 72, 36, 40);
    ctx.fillRect(x + 252, SOL - 72, 36, 40);
    // muret
    contour(x + 188, SOL - 16, 120, 16);
    ctx.fillStyle = "#cfcdc4";
    ctx.fillRect(x + 188, SOL - 16, 120, 16);
}

function dessinerObstacles() {
    for (let i = 0; i < obstacles.length; i++) {
        let o = obstacles[i];
        let x = ecranX(o.x);
        if (x > -130 && x < LARGEUR + 10) {
            if (o.type == "banc") {
                dessinerSprite(BANC, x, SOL - 24);
            } else if (o.type == "cone") {
                dessinerSprite(CONE, x, SOL - 24);
            } else if (o.type == "poubelle") {
                dessinerSprite(POUBELLE, x, SOL - 32);
            } else if (o.type == "trou") {
                // trou
                let tx = arrondir(x);
                ctx.fillStyle = "#6b4f33";
                ctx.fillRect(tx - 4, SOL, 56, P);
                ctx.fillStyle = "#1e1a17";
                ctx.fillRect(tx, SOL, 48, HAUTEUR - SOL);
            } else if (o.type == "blocs") {
                // contours d'abord sinon les lignes sont cassées
                for (let n = 0; n < o.nbBlocs; n++) {
                    dessinerContour(BLOC, x, SOL - 24 * (n + 1));
                }
                for (let n = 0; n < o.nbBlocs; n++) {
                    dessinerCouleurs(BLOC, x, SOL - 24 * (n + 1));
                }
            } else {
                // escalier, pareil contours d'abord
                for (let c = 0; c < ESCALIER.length; c++) {
                    for (let n = 0; n < ESCALIER[c]; n++) {
                        dessinerContour(BETON, x + c * 24, SOL - 24 * (n + 1));
                    }
                }
                for (let c = 0; c < ESCALIER.length; c++) {
                    for (let n = 0; n < ESCALIER[c]; n++) {
                        dessinerCouleurs(BETON, x + c * 24, SOL - 24 * (n + 1));
                    }
                }
            }
        }
    }
}

function dessinerJoueur() {
    // clignote quand il est sonné
    if (sonne > 0 && Math.floor(sonne * 10) % 2 == 0) {
        return;
    }
    // jambes : A, debout, B, debout... et écartées en l'air
    let jambes = JAMBES_DEBOUT;
    if (!auSol) {
        jambes = JAMBES_A;
    } else if (etat == "course" && sonne <= 0) {
        let image = Math.floor(pas / 30) % 4;
        if (image == 0) {
            jambes = JAMBES_A;
        }
        if (image == 2) {
            jambes = JAMBES_B;
        }
    }
    // corps + jambes en un seul dessin
    dessinerSprite(CORPS.concat(jambes), POSITION_JOUEUR - 16, joueurY - 56);
}

function dessinerMeteo() {
    if (meteo == "SNOW") {
        ctx.fillStyle = "white";
        for (let i = 0; i < gouttes.length; i++) {
            ctx.fillRect(arrondir(gouttes[i].x), arrondir(gouttes[i].y), P, P);
        }
    } else if (gouttes.length > 0) {
        ctx.fillStyle = "rgba(220, 230, 255, 0.6)";
        for (let i = 0; i < gouttes.length; i++) {
            ctx.fillRect(arrondir(gouttes[i].x), arrondir(gouttes[i].y), P, 2 * P);
        }
    }
    if (eclair > 0) {
        ctx.fillStyle = "rgba(255, 255, 255, 0.5)";
        ctx.fillRect(0, 0, LARGEUR, HAUTEUR);
    }
}

function dessinerInfos() {
    if (etat == "attente") {
        return;
    }
    ctx.fillStyle = "rgba(0, 0, 0, 0.45)";
    ctx.fillRect(0, 0, LARGEUR, 30);
    ctx.font = "bold 14px Segoe UI, sans-serif";
    ctx.fillStyle = "white";
    ctx.fillText("Jour " + jour, 10, 20);
    if (tempsRestant < 5) {
        ctx.fillStyle = "#ff7b7b";      // rouge à la fin
    }
    ctx.fillText("Heure : " + heure(), 75, 20);
    ctx.fillStyle = "white";
    ctx.fillText(nomMeteo(), 185, 20);
    // barre M1 -> Internef
    let avance = distance / LONGUEUR;
    if (avance > 1) {
        avance = 1;
    }
    ctx.fillText("M1", 262, 20);
    ctx.fillStyle = "rgba(255, 255, 255, 0.3)";
    ctx.fillRect(290, 11, 180, 9);
    ctx.fillStyle = "#ffd700";
    ctx.fillRect(290, 11, 180 * avance, 9);
    ctx.fillStyle = "white";
    ctx.fillText("Internef", 478, 20);
}

// 1 seconde = 1 minute, le cours est à 8h15
function heure() {
    let minutes = 8 * 60 + 15 - Math.ceil(tempsRestant);
    let h = Math.floor(minutes / 60);
    let m = minutes % 60;
    if (m < 10) {
        return "0" + h + ":0" + m;
    }
    return "0" + h + ":" + m;
}

function dessinerMessage() {
    let ligne1 = "";
    let ligne2 = "";
    if (etat == "attente") {
        ligne1 = "UNIL Rush";
        ligne2 = "Clique sur « Nouvelle partie » pour commencer";
    } else if (etat == "pret") {
        ligne1 = "Jour " + jour + " – " + nomMeteo();
        ligne2 = "Appuie sur Espace pour partir du M1";
    } else if (etat == "fini") {
        ligne1 = texteFin;
        ligne2 = "Clique sur « Nouvelle partie » pour rejouer";
    } else {
        return;
    }
    ctx.fillStyle = "rgba(0, 0, 0, 0.55)";
    ctx.fillRect(50, 80, LARGEUR - 100, 80);
    ctx.fillStyle = "white";
    ctx.textAlign = "center";
    ctx.font = "bold 20px Segoe UI, sans-serif";
    ctx.fillText(ligne1, LARGEUR / 2, 112);
    ctx.font = "15px Segoe UI, sans-serif";
    ctx.fillText(ligne2, LARGEUR / 2, 140);
    ctx.textAlign = "left";
}


// ---- au chargement ----

function demarrer() {
    let statut = lireTexte("infoStatut");
    if (statut == "IN_PROGRESS") {
        preparerJournee();       // une partie était déjà lancée
        etat = "pret";
    } else if (statut == "LOST" || statut == "ABANDONED") {
        lireInfos();
        finDePartie();
    } else {
        etat = "attente";
    }
    dernierTemps = performance.now();
    requestAnimationFrame(boucle);
}

demarrer();
