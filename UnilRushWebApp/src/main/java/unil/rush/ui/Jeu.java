package unil.rush.ui;

import unil.rush.domain.DefeatCause;
import unil.rush.domain.Run;
import unil.rush.domain.RunStatus;
import unil.rush.domain.Weather;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Random;

// le jeu de la page Jouer, chaque jour y a 2 parties :
// 1) la course du M1 jusqu'à Internef avant 8h15, le perso court tout seul et on saute avec espace
//    si on arrive en retard -> avertissement
// 2) le cours à Internef : espace pour ouvrir/fermer l'ordi et faut remplir la barre de chargement
//    mais si le prof se retourne et qu'il voit l'ordi ouvert t'es chopé (avertissement aussi)
// c'est PlayBean qui fait avancer le jeu genre 60 fois par seconde (avec le p:poll) et qui prévient le serveur
public class Jeu
{
    private static final int LARGEUR = 560;
    private static final int HAUTEUR = 260;
    private static final int SOL = 224;              // le y du sol
    private static final int LONGUEUR = 3000;        // la distance jusqu'a Internef
    private static final int POSITION_JOUEUR = 90;   // le perso reste toujours à x = 90 (c'est le décor qui défile)

    // les états du jeu : attente, pret, course, arrivee (le message de 2s devant Internef), cours,
    // chope (message de 2s quand le prof t'a vu), reussi (message de 2s aussi) et fini
    private String etat = "attente";
    private String texteFin = "";

    // les infos du jour
    private int jour = 1;
    private int tempsLimite = 15;
    private int nbObstacles = 4;
    private int vitesse = 240;                  // en px par seconde
    private Weather meteo = Weather.CLEAR;      // sa change rien c'est juste pour le décor

    // le perso
    private double distance = 0;
    private double joueurY = SOL;
    private double vitesseY = 0;
    private boolean auSol = true;
    private double sonne = 0;           // combien de temps il est sonné quand il touche un obstacle
    private double tempsRestant = 0;
    private double pas = 0;             // pour faire bouger les jambes

    private List<Obstacle> obstacles = new ArrayList<>();
    private double[] gouttesX = new double[0];
    private double[] gouttesY = new double[0];
    private double eclair = 0;
    private long dernierTemps = 0;
    private long debut = 0;             // le moment ou le message du jour s'affiche
    private long dernierEspace = 0;     // la derniere fois qu'on a appuyé sur espace
    private double transition = 0;      // temps qui reste pour le message de transition (2s)
    private boolean enPause = false;    // true = tout est en pause

    // pour le cours à Internef
    private static final double TEMPS_CHARGEMENT = 6;   // faut 6 secondes d'ordi pour remplir la barre
    private static final double TEMPS_LIGNE = 3;        // le prof met 3 sec pour écrire une ligne au tableau
    private boolean enClasse = false;   // true = on dessine la salle de cours (pas la rue)
    private String profEtat = "ecrit";  // ce que fait le prof : ecrit, tourne, regarde ou chope
    private double profTemps = 0;       // temps avant que le prof fasse autre chose
    private double profX = 116;         // ou il est devant le tableau
    private double craie = 0;           // depuis combien de temps il écrit (pour dessiner le tableau)
    private boolean ordiOuvert = false;
    private double chargement = 0;      // la barre de chargement (0 = vide, 1 = pleine)

    private Graphics2D g;       // pour dessiner l'image

    // un obstacle sur le chemin
    private static class Obstacle
    {
        double x;
        String type;        // banc, cone, poubelle, trou, blocs ou escalier
        int nbBlocs;
        boolean touche;
    }


    // ---- préparer le jour ----

    // les motifs d'obstacles (bloc1 = 1 bloc et bloc2 = 2 blocs l'un sur l'autre)
    private static final String[][] MOTIFS_FACILES = {
            {"banc"},
            {"bloc1"},
            {"cone"},
            {"trou"},
            {"poubelle"},
            {"banc", "bloc1"},
            {"cone", "cone"},
            {"cone", "banc"},
            {"trou", "cone"}
    };
    private static final String[][] MOTIFS_DURS = {
            {"bloc1", "bloc2"},
            {"banc", "bloc2"},
            {"bloc2"},
            {"banc", "banc"},
            {"trou"},
            {"trou", "bloc1"},
            {"poubelle"},
            {"poubelle", "banc"},
            {"cone", "trou"},
            {"bloc2", "trou"}
    };

    // appelé quand on fait nouvelle partie et quand on a gagné le jour (barre pleine)
    public void preparerJournee(Run run, Weather weather)
    {
        // sa vient du domaine (Run)
        jour = run.getDay();
        tempsLimite = run.getTimeLimit();
        nbObstacles = run.getObstacleCount();
        vitesse = run.getSpeed();
        meteo = weather;
        if (meteo == null)
            meteo = Weather.CLEAR;

        distance = 0;
        joueurY = SOL;
        vitesseY = 0;
        auSol = true;
        sonne = 0;
        tempsRestant = tempsLimite;

        // on prend des motifs au hasard, les faciles au début et les durs à la fin
        Random hasard = new Random();
        List<String> suite = new ArrayList<>();
        while (suite.size() < nbObstacles)
        {
            String[][] motifs = MOTIFS_FACILES;
            if (suite.size() >= nbObstacles / 2.0)
                motifs = MOTIFS_DURS;
            String[] motif = motifs[hasard.nextInt(motifs.length)];
            for (int k = 0; k < motif.length && suite.size() < nbObstacles; k++)
                suite.add(motif[k]);
        }

        // l'escalier au milieu et juste après on met rien (pause)
        int milieu = nbObstacles / 2;
        suite.set(milieu, "escalier");
        if (milieu + 1 < suite.size())
            suite.set(milieu + 1, "pause");

        // on place les obstacles avec le meme ecart entre 450 et 2650
        obstacles = new ArrayList<>();
        double place = 2200.0 / nbObstacles;
        for (int i = 0; i < suite.size(); i++)
        {
            String type = suite.get(i);
            int nbBlocs = 0;
            if (type.equals("bloc1"))
            {
                type = "blocs";
                nbBlocs = 1;
            }
            if (type.equals("bloc2"))
            {
                type = "blocs";
                nbBlocs = 2;
            }
            if (!type.equals("pause"))
            {
                Obstacle o = new Obstacle();
                o.x = 450 + i * place;
                o.type = type;
                o.nbBlocs = nbBlocs;
                obstacles.add(o);
            }
        }

        creerMeteo();
        enClasse = false;
        enPause = false;
        etat = "pret";
        debut = System.nanoTime();
    }

    // après le message d'arrivée le cours commence (le prof écrit et l'ordi est fermé)
    private void entrerEnCours()
    {
        enClasse = true;
        etat = "cours";
        profEtat = "ecrit";
        profTemps = 3 + Math.random() * 1.5;    // la 1ere fois il écrit un peu plus longtemps comme sa on a le temps
        profX = 116;
        craie = 0;
        ordiOuvert = false;
        chargement = 0;
    }

    public String getNomMeteo()
    {
        if (meteo == Weather.CLOUDY)
            return "Nuageux";
        if (meteo == Weather.RAIN)
            return "Pluie";
        if (meteo == Weather.SNOW)
            return "Neige";
        if (meteo == Weather.STORM)
            return "Orage";
        return "Soleil";
    }

    // la pluie ou la neige (pour le décor)
    private void creerMeteo()
    {
        int nb = 0;
        if (meteo == Weather.RAIN || meteo == Weather.STORM)
            nb = 90;
        if (meteo == Weather.SNOW)
            nb = 70;
        gouttesX = new double[nb];
        gouttesY = new double[nb];
        for (int i = 0; i < nb; i++)
        {
            gouttesX[i] = Math.random() * LARGEUR;
            gouttesY[i] = Math.random() * HAUTEUR;
        }
    }


    // ---- les méthodes que PlayBean appelle ----

    // true quand le jeu avance (la course, le cours et les messages de transition)
    public boolean isEnJeu()
    {
        return etat.equals("course") || etat.equals("arrivee") || etat.equals("cours") || etat.equals("chope")
                || etat.equals("reussi");
    }

    // après 8h15 t'es en retard (mais tu continues quand meme jusqu'à Internef)
    public boolean isEnRetard()
    {
        return tempsRestant < 0;
    }

    // bouton Pause ou touche P -> on met en pause ou on repart
    public void pause()
    {
        if (!isEnJeu())
            return;         // pas de pause avant de partir ou quand c'est fini
        enPause = !enPause;
        dernierTemps = System.nanoTime();   // sinon le temps de la pause compterait
    }

    public boolean isEnPause()
    {
        return enPause;
    }

    public void finDePartie(Run run)
    {
        etat = "fini";
        enPause = false;
        if (run == null)
            texteFin = "La partie n'existe plus sur le serveur";
        else if (run.getStatus() == RunStatus.ABANDONED)
            texteFin = "Partie abandonnée";
        else if (run.getDefeatCause() == DefeatCause.EXPELLED)
            texteFin = "Renvoyé : 3 avertissements !";
        else if (run.getDefeatCause() == DefeatCause.FELL)
            texteFin = "Tombé dans un trou : game over !";
        else
            texteFin = "Partie terminée";
    }


    // ---- le clavier ----

    // quand on appuie sur espace (avec le p:hotkey)
    public void espace()
    {
        if (enPause)
            return;         // en pause espace marche pas (sinon on pourrait tricher et fermer l'ordi)
        long maintenant = System.nanoTime();
        // si on reste appuyé sur espace le clavier répète la touche super vite donc on les ignore
        boolean repetition = maintenant - dernierEspace < 150000000L;     // moins de 0,15 sec
        dernierEspace = maintenant;
        // juste après un nouveau message on attend un peu sinon on a pas le temps de le lire
        boolean tropTot = maintenant - debut < 700000000L;                // moins de 0,7 sec

        if (etat.equals("pret") && !tropTot)
        {
            etat = "course";
            dernierTemps = maintenant;
        }
        else if (etat.equals("course") && auSol && sonne <= 0)
        {
            vitesseY = -480;
            auSol = false;
        }
        else if (etat.equals("cours") && !repetition)
            ordiOuvert = !ordiOuvert;       // ouvre ou ferme l'ordi
    }


    // ---- la boucle du jeu ----

    // appelé à chaque image (genre 60 fois par seconde)
    // sa renvoie ce qui s'est passé : "" = rien
    // course -> "arrive" (devant Internef) ou "trou"
    // cours -> "chope" (le prof a vu l'ordi, avertissement) ou "gagne" (barre pleine)
    // et à la fin du message "Bien joué" -> "jourSuivant"
    public String avancer()
    {
        long maintenant = System.nanoTime();
        double dt = (maintenant - dernierTemps) / 1000000000.0;
        dernierTemps = maintenant;
        if (dt > 0.05)
            dt = 0.05;      // au cas ou l'onglet était caché
        animerMeteo(dt);

        // les messages de transition restent 2 sec
        if (etat.equals("arrivee") || etat.equals("chope") || etat.equals("reussi"))
        {
            transition = transition - dt;
            if (transition > 0)
                return "";
            if (etat.equals("arrivee"))
            {
                entrerEnCours();
                return "";
            }
            if (etat.equals("chope"))
            {
                // le cours reprend, l'ordi est fermé et le prof réécrit (on garde la barre)
                etat = "cours";
                ordiOuvert = false;
                profEtat = "ecrit";
                profTemps = 1.5 + Math.random() * 2.5;
                return "";
            }
            return "jourSuivant";
        }
        // on avance par petits pas de 1/60 sec sinon on peut passer à travers un obstacle
        int nbPas = (int) Math.ceil(dt * 60);
        for (int i = 0; i < nbPas; i++)
        {
            String evenement;
            if (etat.equals("cours"))
                evenement = mettreAJourCours(dt / nbPas);
            else
                evenement = mettreAJour(dt / nbPas);
            if (!evenement.equals(""))
                return evenement;
        }
        return "";
    }

    private String mettreAJour(double dt)
    {
        // le chrono (après 8h15 il continue, t'es juste en retard)
        tempsRestant = tempsRestant - dt;

        // il court tout seul
        double v = vitesse;
        if (sonne > 0)
        {
            sonne = sonne - dt;     // il est sonné donc il bouge plus
            v = 0;
        }
        // on avance sauf si y a un bloc plus haut que ses pieds
        double nouvelleDistance = distance + v * dt;
        if (hauteurSol(nouvelleDistance) > SOL - joueurY)
            nouvelleDistance = distance;
        pas = pas + (nouvelleDistance - distance);
        distance = nouvelleDistance;

        // le saut et la chute
        double sol = SOL - hauteurSol(distance);
        if (auSol && joueurY < sol)
            auSol = false;          // y a plus rien sous ses pieds donc il tombe
        if (!auSol)
        {
            vitesseY = vitesseY + 1500 * dt;
            joueurY = joueurY + vitesseY * dt;
            if (joueurY >= sol)
            {
                joueurY = sol;
                vitesseY = 0;
                auSol = true;
            }
        }

        // tombé dans un trou = game over
        if (joueurY > HAUTEUR + 60)
            return "trou";

        // si il touche un banc, un cône ou une poubelle il est sonné et perd du temps (sur les blocs on peut monter)
        for (int i = 0; i < obstacles.size(); i++)
        {
            Obstacle o = obstacles.get(i);
            boolean dedans = false;
            if (o.type.equals("banc"))
                dedans = touche(o.x, 50, 22);
            if (o.type.equals("cone"))
                dedans = touche(o.x, 20, 24);
            if (o.type.equals("poubelle"))
                dedans = touche(o.x, 24, 32);
            if (!o.touche && dedans)
            {
                o.touche = true;
                sonne = 1.3;
            }
        }

        // arrivé à Internef -> message pendant 2 sec et après le cours
        if (distance >= LONGUEUR)
        {
            etat = "arrivee";
            transition = 2;
            return "arrive";
        }
        return "";
    }

    // check si il touche un objet
    private boolean touche(double objetX, int largeur, int hauteur)
    {
        double gauche = distance - 10;
        double droite = distance + 10;
        if (droite > objetX && gauche < objetX + largeur && joueurY > SOL - hauteur)
            return true;
        return false;
    }

    // la hauteur du sol à cet endroit (0 = la rue, -1000 = un trou)
    private double hauteurSol(double d)
    {
        double hauteur = 0;
        for (int i = 0; i < obstacles.size(); i++)
        {
            Obstacle o = obstacles.get(i);
            if (o.type.equals("trou") && d > o.x + 6 && d < o.x + 42)
                return -1000;
            if (o.type.equals("blocs"))
            {
                if (d + 10 > o.x && d - 10 < o.x + 24 && o.nbBlocs * 24 > hauteur)
                    hauteur = o.nbBlocs * 24;
            }
            if (o.type.equals("escalier"))
            {
                for (int c = 0; c < ESCALIER.length; c++)
                {
                    double colonneX = o.x + c * 24;
                    if (d + 10 > colonneX && d - 10 < colonneX + 24 && ESCALIER[c] * 24 > hauteur)
                        hauteur = ESCALIER[c] * 24;
                }
            }
        }
        return hauteur;
    }

    private void animerMeteo(double dt)
    {
        for (int i = 0; i < gouttesX.length; i++)
        {
            if (meteo == Weather.SNOW)
            {
                gouttesY[i] = gouttesY[i] + 40 * dt;
                gouttesX[i] = gouttesX[i] - 15 * dt;
            }
            else
            {
                gouttesY[i] = gouttesY[i] + 420 * dt;
                gouttesX[i] = gouttesX[i] - 80 * dt;
            }
            if (gouttesY[i] > HAUTEUR)
            {
                gouttesY[i] = -10;
                gouttesX[i] = Math.random() * (LARGEUR + 100);
            }
        }
        if (meteo == Weather.STORM && Math.random() < 0.003)
            eclair = 0.25;
        if (eclair > 0)
            eclair = eclair - dt;
    }


    // ---- le cours à Internef ----

    private String mettreAJourCours(double dt)
    {
        // le prof écrit au tableau, se retourne, regarde la salle et sa recommence
        profTemps = profTemps - dt;
        if (profTemps <= 0)
        {
            if (profEtat.equals("ecrit"))
            {
                profEtat = "tourne";
                // chaque jour il se retourne un peu plus vite : 0,7 sec au jour 1, 0,4 sec au jour 7
                // et après encore 0,02 sec de moins par jour jusqu'à 0,3 sec
                profTemps = 0.7 - 0.05 * (jour - 1);
                if (jour > 7)
                    profTemps = 0.4 - 0.02 * (jour - 7);
                if (profTemps < 0.3)
                    profTemps = 0.3;
            }
            else if (profEtat.equals("tourne"))
            {
                profEtat = "regarde";
                profTemps = 1.5 + Math.random() * 1.5;
            }
            else
            {
                profEtat = "ecrit";
                profTemps = 1.5 + Math.random() * 2.5;
            }
        }

        // quand il écrit la craie avance (4 lignes et après il efface tout)
        if (profEtat.equals("ecrit"))
        {
            craie = craie + dt;
            if (craie >= 4 * TEMPS_LIGNE)
                craie = 0;
        }
        // il marche jusqu'à la craie (sa main est à 36 px à droite)
        double cible = mainX() - 36;
        if (profX < cible)
            profX = Math.min(cible, profX + 240 * dt);
        if (profX > cible)
            profX = Math.max(cible, profX - 240 * dt);

        // l'ordi
        if (ordiOuvert)
        {
            // il regarde et ton ordi est ouvert -> chopé ! (avertissement + message 2 sec)
            if (profEtat.equals("regarde"))
            {
                profEtat = "chope";
                etat = "chope";
                transition = 2;
                return "chope";
            }
            chargement = chargement + dt / TEMPS_CHARGEMENT;
            if (chargement >= 1)
            {
                // barre pleine -> message 2 sec et après jour suivant
                chargement = 1;
                etat = "reussi";
                transition = 2;
                return "gagne";
            }
        }
        return "";
    }

    // ou est la craie sur la ligne qu'il est en train d'écrire
    private double mainX()
    {
        double lignes = craie / TEMPS_LIGNE;
        double partie = lignes - (int) lignes;      // entre 0 et 1 sur la ligne
        return 148 + partie * 264;
    }


    // ---- le dessin (pixel art) ----

    // la taille d'un carré
    private static final int P = 4;
    // le contour noir
    private static final Color CONTOUR = Color.decode("#14141a");
    private static final int EPAISSEUR = 3;      // en pixels

    // contour noir autour d'un rectangle (faut le faire avant la couleur)
    private void contour(int x, int y, int largeur, int hauteur)
    {
        g.setColor(CONTOUR);
        g.fillRect(x - EPAISSEUR, y - EPAISSEUR, largeur + 2 * EPAISSEUR, hauteur + 2 * EPAISSEUR);
    }

    private int arrondir(double v)
    {
        return (int) Math.round(v / P) * P;
    }

    // les dessins c'est du texte : 1 lettre = 1 carré et "." = rien
    private Color couleur(char lettre)
    {
        switch (lettre)
        {
            case 'h': return Color.decode("#3a2416");   // cheveux
            case 'p': return Color.decode("#ffcc99");   // peau
            case 'e': return Color.decode("#1d1d1d");   // oeil
            case 'b': return Color.decode("#ff3b3b");   // t-shirt
            case 's': return Color.decode("#ffd23f");   // sac
            case 'j': return Color.decode("#2f6bff");   // jean
            case 'k': return Color.decode("#1b3f9e");   // jean mais plus foncé
            case 'c': return Color.decode("#f5f5f5");   // baskets
            case 'm': return Color.decode("#d07a35");   // banc
            case 'n': return Color.decode("#8a4a1a");   // banc foncé
            case 'f': return Color.decode("#3d3d3d");   // pieds du banc
            case 'r': return Color.decode("#e8672a");   // briques
            case 'o': return Color.decode("#7d2c0d");   // joints
            case 'w': return Color.decode("#f2f1ea");   // béton clair
            case 'g': return Color.decode("#cfcdc4");   // béton
            case 'q': return Color.decode("#93918a");   // béton foncé
            case 'a': return Color.decode("#ff7b00");   // cône
            case 'i': return Color.decode("#ffffff");   // cône blanc
            case 'u': return Color.decode("#2fae4f");   // poubelle
            case 'l': return Color.decode("#62d27f");   // poubelle clair
            case 'd': return Color.decode("#1b6a33");   // couvercle
            case 'v': return Color.decode("#2fb54d");   // sapin
            case 't': return Color.decode("#8a5a2e");   // tronc
            case 'y': return Color.decode("#ffe14d");   // soleil
            // pour le cours
            case 'G': return Color.decode("#c4c4c4");   // cheveux gris du prof
            case 'L': return Color.decode("#6f7782");   // lunettes du prof
            case 'S': return Color.decode("#b3a395");   // barbe de 3 jours du prof
            case 'H': return Color.decode("#ffcc99");   // bras du prof (pareil que la peau mais comme sa ils deviennent pas rouges)
            case 'Q': return Color.decode("#8cc0ec");   // polo bleu du prof
            case 'K': return Color.decode("#5b8fc4");   // col du polo
            case 'P': return Color.decode("#3b3d52");   // pantalon du prof
            case 'X': return Color.decode("#ff7563");   // prof rouge de colère
            case 'D': return Color.decode("#8d5524");   // peau foncée
            case 'N': return Color.decode("#231c18");   // cheveux noirs
            case 'B': return Color.decode("#f0c64a");   // cheveux blonds
            case 'R': return Color.decode("#c8562b");   // cheveux roux
            case 'V': return Color.decode("#3fbf6a");   // pull vert
            case 'M': return Color.decode("#9b5de5");   // pull violet
            case 'A': return Color.decode("#3a8fe8");   // pull bleu
            case 'O': return Color.decode("#ff9f43");   // pull orange
            default: return CONTOUR;
        }
    }

    // le perso : le corps et après les jambes
    private static final String[] CORPS = {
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
    };
    private static final String[] JAMBES_DEBOUT = {
            "..jjjj..",
            "..kkjj..",
            "..kkjj..",
            "..cccc.."
    };
    // pas 1
    private static final String[] JAMBES_A = {
            "..jjjj..",
            "..kk.jj.",
            ".kk...jj",
            ".cc...cc"
    };
    // pas 2
    private static final String[] JAMBES_B = {
            "..jjjj..",
            "..jj.kk.",
            ".jj...kk",
            ".cc...cc"
    };
    private static final String[] BANC = {
            "mmmmmmmmmmmmm",
            "nnnnnnnnnnnnn",
            ".f.........f.",
            ".f.........f.",
            ".f.........f.",
            ".f.........f."
    };
    // bloc en briques (24x24)
    private static final String[] BLOC = {
            "rrrrro",
            "rrrrro",
            "oooooo",
            "rrorrr",
            "rrorrr",
            "oooooo"
    };
    // cône
    private static final String[] CONE = {
            "..a..",
            "..i..",
            ".aaa.",
            ".iii.",
            "aaaaa",
            "aaaaa"
    };
    // poubelle
    private static final String[] POUBELLE = {
            ".dddd.",
            "dddddd",
            "uluuuu",
            "uluuuu",
            "uluuuu",
            "uluuuu",
            "uluuuu",
            ".uuuu."
    };
    // bloc de béton pour l'escalier
    private static final String[] BETON = {
            "wwwwwq",
            "wggggq",
            "wggggq",
            "wggggq",
            "wggggq",
            "qqqqqq"
    };
    // nb de blocs par colonne de l'escalier
    private static final int[] ESCALIER = {1, 2, 3, 2, 1};
    // sapin
    private static final String[] SAPIN = {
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
    };
    private static final String[] SOLEIL = {
            "..yyy..",
            ".yyyyy.",
            "yyyyyyy",
            "yyyyyyy",
            "yyyyyyy",
            ".yyyyy.",
            "..yyy.."
    };
    // un étudiant de dos : '1' = cheveux, '2' = pull, '3' = peau (les vraies couleurs on les met avec remplacer)
    private static final String[] ELEVE = {
            "..1111..",
            ".111111.",
            ".111111.",
            "31111113",
            ".111111.",
            "..3333..",
            ".222222.",
            "22222222",
            "22222222",
            "22222222"
    };
    // pareil mais avec une coupe afro
    private static final String[] ELEVE_AFRO = {
            ".111111.",
            "11111111",
            "11111111",
            "11111111",
            "11111111",
            ".111111.",
            "..3333..",
            ".222222.",
            "22222222",
            "22222222"
    };
    // un étudiant tourné à droite (il parle à son voisin) donc on voit sa tête de profil
    private static final String[] ELEVE_PROFIL = {
            "..1111..",
            ".111111.",
            ".1111333",
            ".11133e3",
            ".1133333",
            "..33333.",
            ".222222.",
            "22222222",
            "22222222",
            "22222222"
    };
    // moi de dos (t-shirt rouge et sac jaune comme dans la course)
    private static final String[] JOUEUR_DOS = {
            "..hhhh..",
            ".hhhhhh.",
            ".hhhhhh.",
            "phhhhhhp",
            ".hhhhhh.",
            "..pppp..",
            ".bbbbbb.",
            "bbssssbb",
            "bbssssbb",
            "bbssssbb"
    };
    // le prof : cheveux gris courts, lunettes, barbe de 3 jours et polo bleu
    // de dos quand il écrit au tableau (bras levé avec la craie)
    private static final String[] PROF_DOS = {
            ".........i",
            ".........p",
            "...GGGG..p",
            "..GGGGGG.p",
            "..GGGGGG.p",
            "..pGGGGp.p",
            "..GGGGGG.Q",
            "...pppp.QQ",
            ".QQQKKQQQ.",
            ".QQQQQQQ..",
            ".QQQQQQQ..",
            ".pQQQQQQ..",
            ".pQQQQQQ..",
            ".pQQQQQQ..",
            "..PPPPPP..",
            "..PP..PP..",
            "..PP..PP..",
            ".fff..fff."
    };
    // de profil quand il se retourne
    private static final String[] PROF_PROFIL = {
            "...GGGG...",
            "..GGGGGG..",
            "..GGGpppp.",
            "..GGLLeLp.",
            "..GGppppp.",
            "...pSSSe..",
            "....SSS...",
            "....pp....",
            "...QQQQ...",
            "..QQQQQQ..",
            "..QQQQQQ..",
            "..QQQQQp..",
            "..QQQQQp..",
            "...QQQQ...",
            "...PPPP...",
            "...PPPP...",
            "...PPPP...",
            "...fffff.."
    };
    // de face quand il regarde la salle
    private static final String[] PROF_FACE = {
            "..GGGGGG..",
            ".GGGGGGGG.",
            ".GppppppG.",
            ".pLeLLeLp.",
            ".pppppppp.",
            ".pSSeeSSp.",
            "..SSSSSS..",
            "...pppp...",
            "QQQKppKQQQ",
            "QQQQKKQQQQ",
            "QQQQQQQQQQ",
            "HQQQQQQQQH",
            "HQQQQQQQQH",
            "HQQQQQQQQH",
            "..PPPPPP..",
            "..PP..PP..",
            "..PP..PP..",
            ".fff..fff."
    };
    // la largeur des mots à la craie
    private static final int[] MOTS = {20, 12, 28, 16, 8, 24, 16, 20, 12, 24, 32, 8};
    // les autres étudiants (8 au 1er rang et 6 au 2e) : cheveux, pull, peau (p = claire, D = foncée)
    // et la forme : "dos", "afro", "droite" ou "gauche" (tourné vers le voisin)
    private static final char[] CHEVEUX = {'B', 'N', 'h', 'N', 'h', 'N', 'B', 'N', 'R', 'N', 'h', 'B', 'N', 'h'};
    private static final char[] PULLS = {'A', 'O', 'M', 'V', 'A', 'V', 'M', 'O', 'V', 'M', 'A', 'O', 'V', 'A'};
    private static final char[] PEAUX = {'p', 'D', 'p', 'D', 'p', 'p', 'p', 'D', 'p', 'D', 'p', 'p', 'D', 'p'};
    private static final String[] FORMES = {"dos", "afro", "dos", "droite", "gauche", "dos", "dos", "dos",
            "dos", "afro", "dos", "dos", "dos", "dos"};

    // renvoie le meme dessin mais avec une lettre changée (donc une autre couleur)
    private String[] remplacer(String[] sprite, char avant, char apres)
    {
        String[] nouveau = new String[sprite.length];
        for (int i = 0; i < sprite.length; i++)
            nouveau[i] = sprite[i].replace(avant, apres);
        return nouveau;
    }

    // d'abord le contour et après les couleurs
    private void dessinerSprite(String[] sprite, double x, double y)
    {
        dessinerContour(sprite, x, y);
        dessinerCouleurs(sprite, x, y);
    }

    // le contour noir
    private void dessinerContour(String[] sprite, double x, double y)
    {
        int gauche = arrondir(x);
        int haut = arrondir(y);
        for (int ligne = 0; ligne < sprite.length; ligne++)
        {
            for (int col = 0; col < sprite[ligne].length(); col++)
            {
                if (sprite[ligne].charAt(col) != '.')
                    contour(gauche + col * P, haut + ligne * P, P, P);
            }
        }
    }

    // les couleurs
    private void dessinerCouleurs(String[] sprite, double x, double y)
    {
        int gauche = arrondir(x);
        int haut = arrondir(y);
        for (int ligne = 0; ligne < sprite.length; ligne++)
        {
            for (int col = 0; col < sprite[ligne].length(); col++)
            {
                char lettre = sprite[ligne].charAt(col);
                if (lettre != '.')
                {
                    g.setColor(couleur(lettre));
                    g.fillRect(gauche + col * P, haut + ligne * P, P, P);
                }
            }
        }
    }

    // la position à l'écran
    private double ecranX(double x)
    {
        return x - distance + POSITION_JOUEUR;
    }

    // l'image du jeu en texte pour mettre dans le <img> de la page (data:image/png;base64,...)
    public String getImage()
    {
        BufferedImage image = new BufferedImage(LARGEUR, HAUTEUR, BufferedImage.TYPE_INT_RGB);
        g = image.createGraphics();
        if (enClasse)
            dessinerSalle();        // le cours à Internef
        else
        {
            // la course
            dessinerCiel();
            dessinerDecor();
            dessinerSol();
            dessinerMetro();
            dessinerInternef();
            dessinerObstacles();
            dessinerJoueur();
            dessinerMeteo();
        }
        g.dispose();

        // on met l'image en PNG et après en texte
        // le PNG est un peu moins compressé, c'est plus rapide pour arriver à 60 images par seconde
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try
        {
            ImageIO.setUseCache(false);     // tout en mémoire (pas de fichier temporaire)
            ImageWriter ecrivain = ImageIO.getImageWritersByFormatName("png").next();
            ImageWriteParam reglages = ecrivain.getDefaultWriteParam();
            reglages.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            reglages.setCompressionQuality(0.75f);
            ImageOutputStream sortie = ImageIO.createImageOutputStream(png);
            ecrivain.setOutput(sortie);
            ecrivain.write(null, new IIOImage(image, null, null), reglages);
            sortie.close();
            ecrivain.dispose();
        }
        catch (IOException e)
        {
            return "";
        }
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(png.toByteArray());
    }

    // les 4 couleurs du ciel selon la météo (on s'en sert aussi pour les fenetres de la salle)
    private String[] couleursCiel()
    {
        if (meteo == Weather.CLOUDY)
            return new String[] {"#6f87a3", "#7f96b0", "#90a6bd", "#a3b6ca"};
        if (meteo == Weather.RAIN)
            return new String[] {"#4b5a6e", "#58687c", "#66778a", "#768799"};
        if (meteo == Weather.SNOW)
            return new String[] {"#9fb0c2", "#adbccc", "#bcc9d6", "#cbd5e0"};
        if (meteo == Weather.STORM)
            return new String[] {"#232a38", "#2d3545", "#384152", "#444e60"};
        return new String[] {"#2b74e0", "#3f8ae9", "#58a2f1", "#7dbaf7"};
    }

    private void dessinerCiel()
    {
        // le ciel en 4 bandes
        String[] bandes = couleursCiel();
        for (int i = 0; i < 4; i++)
        {
            g.setColor(Color.decode(bandes[i]));
            g.fillRect(0, i * 56, LARGEUR, 56);
        }

        if (meteo == Weather.CLEAR)
            dessinerSprite(SOLEIL, LARGEUR - 96, 44);
        else
        {
            g.setColor(new Color(255, 255, 255, 179));
            if (meteo == Weather.RAIN || meteo == Weather.STORM)
                g.setColor(new Color(190, 195, 205, 230));
            double decalage = (distance * 0.1) % 170;
            for (int i = 0; i < 5; i++)
                nuage(i * 170 - decalage, 52 + (i % 2) * 24);
        }
    }

    // nuage
    private void nuage(double gauche, int y)
    {
        int x = arrondir(gauche);
        g.fillRect(x + 12, y, 24, P);
        g.fillRect(x + 4, y + P, 44, P);
        g.fillRect(x, y + 2 * P, 52, 2 * P);
    }

    private void dessinerDecor()
    {
        // les batiments au fond
        Color couleurMur = Color.decode("#8b9fbb");
        Color couleurFenetre = Color.decode("#cfe0f7");
        if (meteo == Weather.STORM)
        {
            couleurMur = Color.decode("#4b5569");
            couleurFenetre = Color.decode("#69758c");
        }
        double decalage = (distance * 0.3) % 480;
        for (int i = 0; i < 7; i++)
        {
            int h = 80 + (i % 3) * 20;
            int x = arrondir(i * 160 - decalage);
            g.setColor(couleurMur);
            g.fillRect(x, SOL - h, 112, h);
            g.setColor(couleurFenetre);
            for (int y = SOL - h + 12; y < SOL - 16; y = y + 20)
            {
                for (int col = 0; col < 6; col++)
                    g.fillRect(x + 12 + col * 16, y, 8, 8);
            }
        }
        // les sapins
        decalage = (distance * 0.6) % 220;
        for (int i = 0; i < 4; i++)
        {
            double x = i * 220 - decalage + 60;
            dessinerSprite(SAPIN, x - 26, SOL - 76);
        }
    }

    private void dessinerSol()
    {
        g.setColor(Color.decode("#9497b0"));
        if (meteo == Weather.SNOW)
            g.setColor(Color.decode("#e9eef3"));
        g.fillRect(0, SOL, LARGEUR, HAUTEUR - SOL);
        // le bord du trottoir
        g.setColor(Color.decode("#e6e6f0"));
        g.fillRect(0, SOL, LARGEUR, P);
        g.setColor(CONTOUR);
        g.fillRect(0, SOL, LARGEUR, EPAISSEUR);
        // les joints des pavés
        g.setColor(new Color(0, 0, 0, 64));
        double decalage = distance % 40;
        for (double x = -decalage; x < LARGEUR; x = x + 40)
            g.fillRect(arrondir(x), SOL + 3 * P, P, HAUTEUR - SOL - 3 * P);
    }

    private void dessinerMetro()
    {
        // le M1 au départ
        int x = arrondir(ecranX(-140));
        if (x < -140)
            return;      // on le voit plus
        int y = SOL - 64;
        // les contours
        contour(x + 4, y, 120, 8);
        contour(x, y + 8, 128, 44);
        contour(x + 4, y + 52, 120, 4);
        contour(x + 12, y + 56, 16, 8);
        contour(x + 100, y + 56, 16, 8);
        // la caisse
        g.setColor(Color.decode("#f2f4f7"));
        g.fillRect(x, y + 8, 128, 44);
        // les parties bleues
        g.setColor(Color.decode("#3949c4"));
        g.fillRect(x + 4, y, 120, 8);
        g.fillRect(x, y + 36, 128, 4);
        g.fillRect(x + 48, y + 12, 20, 40);
        // les fenetres
        g.setColor(Color.decode("#8fd3ff"));
        g.fillRect(x + 8, y + 12, 32, 16);
        g.fillRect(x + 52, y + 16, 12, 16);
        g.fillRect(x + 76, y + 12, 24, 16);
        g.fillRect(x + 108, y + 12, 16, 20);
        // la plaque M1 (le texte "M1" c'est la page qui l'écrit)
        g.setColor(Color.decode("#3949c4"));
        g.fillRect(x + 96, y + 36, 28, 16);
        // les roues
        g.setColor(Color.decode("#333333"));
        g.fillRect(x + 4, y + 52, 120, 4);
        g.fillRect(x + 12, y + 56, 16, 8);
        g.fillRect(x + 100, y + 56, 16, 8);
    }

    private void dessinerInternef()
    {
        int x = arrondir(ecranX(LONGUEUR - 30));
        if (x > LARGEUR)
            return;      // on le voit pas encore
        // la tour
        contour(x + 100, SOL - 188, 200, 188);
        g.setColor(Color.decode("#7a7268"));
        g.fillRect(x + 100, SOL - 188, 200, 188);
        // les fenetres des étages
        g.setColor(Color.decode("#bfe3ff"));
        for (int ligne = 0; ligne < 5; ligne++)
        {
            for (int col = 0; col < 12; col++)
                g.fillRect(x + 108 + col * 16, SOL - 180 + ligne * 20, 12, 8);
        }
        // la corniche
        g.setColor(Color.decode("#57534c"));
        g.fillRect(x + 96, SOL - 88, 208, 4);
        // le panneau (le texte "Internef" c'est la page qui l'écrit) et l'entrée
        g.setColor(Color.decode("#2b2b2b"));
        g.fillRect(x + 104, SOL - 80, 88, 24);
        g.setColor(Color.decode("#3a3a3a"));
        g.fillRect(x + 120, SOL - 48, 52, 48);
        g.setColor(Color.decode("#8fd3ff"));
        g.fillRect(x + 124, SOL - 44, 20, 44);
        g.fillRect(x + 148, SOL - 44, 20, 44);
        // les vitres du hall
        g.setColor(Color.decode("#bfe3ff"));
        g.fillRect(x + 204, SOL - 72, 36, 40);
        g.fillRect(x + 252, SOL - 72, 36, 40);
        // le muret
        contour(x + 188, SOL - 16, 120, 16);
        g.setColor(Color.decode("#cfcdc4"));
        g.fillRect(x + 188, SOL - 16, 120, 16);
    }

    private void dessinerObstacles()
    {
        for (int i = 0; i < obstacles.size(); i++)
        {
            Obstacle o = obstacles.get(i);
            double x = ecranX(o.x);
            if (x > -130 && x < LARGEUR + 10)
            {
                if (o.type.equals("banc"))
                    dessinerSprite(BANC, x, SOL - 24);
                else if (o.type.equals("cone"))
                    dessinerSprite(CONE, x, SOL - 24);
                else if (o.type.equals("poubelle"))
                    dessinerSprite(POUBELLE, x, SOL - 32);
                else if (o.type.equals("trou"))
                {
                    // le trou
                    int tx = arrondir(x);
                    g.setColor(Color.decode("#6b4f33"));
                    g.fillRect(tx - 4, SOL, 56, P);
                    g.setColor(Color.decode("#1e1a17"));
                    g.fillRect(tx, SOL, 48, HAUTEUR - SOL);
                }
                else if (o.type.equals("blocs"))
                {
                    // les contours d'abord sinon les lignes sont cassées
                    for (int n = 0; n < o.nbBlocs; n++)
                        dessinerContour(BLOC, x, SOL - 24 * (n + 1));
                    for (int n = 0; n < o.nbBlocs; n++)
                        dessinerCouleurs(BLOC, x, SOL - 24 * (n + 1));
                }
                else
                {
                    // l'escalier, pareil les contours d'abord
                    for (int c = 0; c < ESCALIER.length; c++)
                    {
                        for (int n = 0; n < ESCALIER[c]; n++)
                            dessinerContour(BETON, x + c * 24, SOL - 24 * (n + 1));
                    }
                    for (int c = 0; c < ESCALIER.length; c++)
                    {
                        for (int n = 0; n < ESCALIER[c]; n++)
                            dessinerCouleurs(BETON, x + c * 24, SOL - 24 * (n + 1));
                    }
                }
            }
        }
    }

    private void dessinerJoueur()
    {
        // il clignote quand il est sonné
        if (sonne > 0 && (int) Math.floor(sonne * 10) % 2 == 0)
            return;
        // les jambes : A, debout, B, debout... et écartées quand il saute
        String[] jambes = JAMBES_DEBOUT;
        if (!auSol)
            jambes = JAMBES_A;
        else if (etat.equals("course") && sonne <= 0)
        {
            int image = (int) Math.floor(pas / 30) % 4;
            if (image == 0)
                jambes = JAMBES_A;
            if (image == 2)
                jambes = JAMBES_B;
        }
        // corps + jambes : tous les contours et après toutes les couleurs (sinon y a une ligne noire à la ceinture)
        dessinerContour(CORPS, POSITION_JOUEUR - 16, joueurY - 56);
        dessinerContour(jambes, POSITION_JOUEUR - 16, joueurY - 16);
        dessinerCouleurs(CORPS, POSITION_JOUEUR - 16, joueurY - 56);
        dessinerCouleurs(jambes, POSITION_JOUEUR - 16, joueurY - 16);
    }

    private void dessinerMeteo()
    {
        if (meteo == Weather.SNOW)
        {
            g.setColor(Color.WHITE);
            for (int i = 0; i < gouttesX.length; i++)
                g.fillRect(arrondir(gouttesX[i]), arrondir(gouttesY[i]), P, P);
        }
        else if (gouttesX.length > 0)
        {
            g.setColor(new Color(220, 230, 255, 153));
            for (int i = 0; i < gouttesX.length; i++)
                g.fillRect(arrondir(gouttesX[i]), arrondir(gouttesY[i]), P, 2 * P);
        }
        if (eclair > 0)
        {
            g.setColor(new Color(255, 255, 255, 128));
            g.fillRect(0, 0, LARGEUR, HAUTEUR);
        }
    }


    // ---- le dessin du cours ----

    // la salle vue du fond : le prof au tableau, 2 rangs d'étudiants et moi au 2e rang
    private void dessinerSalle()
    {
        // le mur et le sol
        g.setColor(Color.decode("#efe3c8"));
        g.fillRect(0, 0, LARGEUR, 156);
        g.setColor(Color.decode("#8f6b4a"));
        g.fillRect(0, 156, LARGEUR, HAUTEUR - 156);
        g.setColor(CONTOUR);
        g.fillRect(0, 156, LARGEUR, EPAISSEUR);

        // les fenetres, dehors on voit la météo du jour
        dessinerFenetre(24);
        dessinerFenetre(464);
        dessinerTableau();
        dessinerProf();

        // 1er rang : 8 étudiants (centrés)
        for (int i = 0; i < 8; i++)
            dessinerSprite(eleve(i), 40 + i * 64, 140);
        dessinerTable(180, 16);

        // 2e rang : 7 places et moi pile au milieu avec mon ordi devant
        dessinerOrdi();
        int numero = 8;
        for (int i = 0; i < 7; i++)
        {
            if (i == 3)
                dessinerSprite(JOUEUR_DOS, 48 + i * 72, 192);
            else
            {
                dessinerSprite(eleve(numero), 48 + i * 72, 192);
                numero++;
            }
        }
        dessinerTable(232, 28);
    }

    // renvoie l'étudiant numero ... avec sa forme et ses couleurs (cheveux, pull, peau)
    private String[] eleve(int numero)
    {
        String[] sprite = ELEVE;
        if (FORMES[numero].equals("afro"))
            sprite = ELEVE_AFRO;
        if (FORMES[numero].equals("droite"))
            sprite = ELEVE_PROFIL;
        if (FORMES[numero].equals("gauche"))
            sprite = miroir(ELEVE_PROFIL);
        sprite = remplacer(sprite, '1', CHEVEUX[numero]);
        sprite = remplacer(sprite, '2', PULLS[numero]);
        return remplacer(sprite, '3', PEAUX[numero]);
    }

    // le meme dessin mais retourné (gauche <-> droite)
    private String[] miroir(String[] sprite)
    {
        String[] nouveau = new String[sprite.length];
        for (int i = 0; i < sprite.length; i++)
            nouveau[i] = new StringBuilder(sprite[i]).reverse().toString();
        return nouveau;
    }

    // une fenetre avec le ciel du jour et la pluie ou la neige en petit
    private void dessinerFenetre(int x)
    {
        int y = 44;
        contour(x, y, 72, 64);
        String[] bandes = couleursCiel();
        for (int i = 0; i < 4; i++)
        {
            g.setColor(Color.decode(bandes[i]));
            g.fillRect(x, y + i * 16, 72, 16);
        }
        g.setColor(new Color(220, 230, 255, 200));
        int hauteurGoutte = 4;
        if (meteo == Weather.SNOW)
        {
            g.setColor(Color.WHITE);
            hauteurGoutte = 2;
        }
        for (int i = 0; i < gouttesX.length; i = i + 2)
        {
            // on met la goutte à la taille de la fenetre
            int gx = x + (int) (gouttesX[i] / LARGEUR * 72);
            int gy = y + (int) (gouttesY[i] / HAUTEUR * 64);
            if (gx >= x && gx < x + 70 && gy >= y && gy < y + 60)
                g.fillRect(gx, gy, 2, hauteurGoutte);
        }
        if (eclair > 0)
        {
            g.setColor(new Color(255, 255, 255, 128));
            g.fillRect(x, y, 72, 64);
        }
        // le cadre blanc en croix
        g.setColor(Color.decode("#f2f1ea"));
        g.fillRect(x + 34, y, P, 64);
        g.fillRect(x, y + 30, 72, P);
    }

    private void dessinerTableau()
    {
        // le cadre en bois et le tableau vert (le titre c'est la page qui l'écrit)
        contour(128, 36, 304, 96);
        g.setColor(Color.decode("#a0673a"));
        g.fillRect(128, 36, 304, 96);
        g.setColor(Color.decode("#2f5f46"));
        g.fillRect(136, 44, 288, 80);
        // ce que le prof a deja écrit à la craie, ligne par ligne
        g.setColor(Color.decode("#e8eee8"));
        for (int ligne = 0; ligne < 4; ligne++)
        {
            double fait = craie / TEMPS_LIGNE - ligne;      // 0 = pas commencée et 1 = finie
            if (fait > 1)
                fait = 1;
            int fin = 148 + arrondir(fait * 264);
            int x = 148;
            int numero = ligne * 3;                          // pour que les lignes soient pas toutes pareilles
            while (x < fin)
            {
                int largeur = MOTS[numero % MOTS.length];
                if (x + largeur > fin)
                    largeur = fin - x;
                g.fillRect(x, 68 + ligne * 12, largeur, P);
                x = x + largeur + 8;
                numero++;
            }
        }
        // le rebord pour la craie
        contour(136, 132, 288, P);
        g.setColor(Color.decode("#7d4f2b"));
        g.fillRect(136, 132, 288, P);
    }

    private void dessinerProf()
    {
        int y = 156 - 72;       // les pieds sur le sol
        if (profEtat.equals("ecrit"))
            dessinerSprite(PROF_DOS, profX, y);
        else if (profEtat.equals("tourne"))
            dessinerSprite(PROF_PROFIL, profX, y);
        else if (profEtat.equals("regarde"))
        {
            dessinerSprite(PROF_FACE, profX, y);
            // il explique son cours donc une bulle avec "..."
            int x = arrondir(profX) + 44;
            contour(x, 72, 32, 16);
            g.setColor(Color.WHITE);
            g.fillRect(x, 72, 32, 16);
            g.setColor(CONTOUR);
            for (int i = 0; i < 3; i++)
                g.fillRect(x + 6 + i * 8, 78, P, P);
        }
        else
        {
            // chopé : il devient tout rouge avec un gros "!"
            dessinerSprite(remplacer(PROF_FACE, 'p', 'X'), profX, y);
            int x = arrondir(profX) + 16;
            contour(x, 48, 8, 20);
            contour(x, 72, 8, 8);
            g.setColor(Color.decode("#ff3b3b"));
            g.fillRect(x, 48, 8, 20);
            g.fillRect(x, 72, 8, 8);
        }
    }

    // une rangée de tables (le dessus en clair)
    private void dessinerTable(int y, int hauteur)
    {
        contour(0, y, LARGEUR, hauteur);
        g.setColor(Color.decode("#a8703e"));
        g.fillRect(0, y, LARGEUR, hauteur);
        g.setColor(Color.decode("#d39a5e"));
        g.fillRect(0, y, LARGEUR, P);
    }

    // mon ordi sur la table devant moi, centré (le milieu de l'image c'est 280)
    // on me voit de dos donc quand il est ouvert on voit l'écran qui dépasse au dessus de ma tete
    private void dessinerOrdi()
    {
        int x = 252;
        if (!ordiOuvert)
            return;         // fermé il est à plat sur la table donc on le voit pas
        // ouvert : l'écran (la barre elle est dans le bandeau en haut)
        contour(x, 176, 56, 36);
        g.setColor(Color.decode("#4a4f5a"));
        g.fillRect(x, 176, 56, 36);
        g.setColor(Color.decode("#dff1ff"));
        g.fillRect(x + 4, 180, 48, 28);
        // du texte qui défile vers le haut quand on utilise l'ordi (il monte en meme temps que la barre)
        int monte = (int) (chargement * 48);
        g.setColor(Color.decode("#5a6478"));
        for (int i = 0; i < 8; i++)
        {
            int y = 182 + i * 4 - monte % 4;
            if (y >= 181 && y <= 204)
            {
                int numero = (i + monte / 4) * 3;       // le numero de la ligne pour que les mots changent
                int mx = x + 6;
                while (mx < x + 48)
                {
                    int largeur = MOTS[numero % MOTS.length] / 2;
                    if (mx + largeur > x + 50)
                        largeur = x + 50 - mx;
                    g.fillRect(mx, y, largeur, 2);
                    mx = mx + largeur + 3;
                    numero++;
                }
            }
        }
    }


    // ---- le texte (c'est la page qui l'écrit par dessus l'image) ----

    // en haut : jour, heure, météo et la barre (pas avant la 1ere partie)
    public boolean isAfficherInfos()
    {
        return !etat.equals("attente");
    }

    public int getJour()
    {
        return jour;
    }

    // 1 seconde = 1 minute et le cours est à 8h15
    public String getHeure()
    {
        int minutes = 8 * 60 + 15 - (int) Math.ceil(tempsRestant);
        int h = minutes / 60;
        int m = minutes % 60;
        if (m < 10)
            return "0" + h + ":0" + m;
        return "0" + h + ":" + m;
    }

    // en rouge à la fin
    public boolean isHeureRouge()
    {
        return tempsRestant < 5;
    }

    // barre M1 -> Internef (180 px quand on est arrivé)
    public int getLargeurBarre()
    {
        double avance = distance / LONGUEUR;
        if (avance > 1)
            avance = 1;
        return (int) (180 * avance);
    }

    // le message au milieu (pas pendant la course ni le cours, sauf si pause)
    public boolean isAfficherMessage()
    {
        if (enPause)
            return true;
        return !etat.equals("course") && !etat.equals("cours");
    }

    // dans la salle le message est en bas pour qu'on voit le prof
    public int getHautMessage()
    {
        if (enClasse)
            return 172;
        return 80;
    }

    public String getLigne1()
    {
        if (enPause)
            return "Pause";
        if (etat.equals("attente"))
            return "UNIL Rush";
        if (etat.equals("pret"))
            return "JOUR " + jour + " – " + getNomMeteo();
        if (etat.equals("arrivee") && isEnRetard())
            return "En retard : +1 avertissement !";
        if (etat.equals("arrivee"))
            return "Bien joué, vous êtes arrivé à l'heure !";
        if (etat.equals("chope"))
            return "Chopé par le prof : +1 avertissement !";
        if (etat.equals("reussi"))
            return "Bien joué !";
        return texteFin;
    }

    public String getLigne2()
    {
        if (enPause)
            return "Appuie sur P ou sur « Reprendre » pour continuer";
        if (etat.equals("attente"))
            return "Clique sur « Nouvelle partie » pour commencer";
        if (etat.equals("pret"))
            return "Appuie sur Espace pour partir du M1";
        if (etat.equals("arrivee"))
            return "Au cours : Espace pour ouvrir / fermer l'ordi quand le prof écrit";
        if (etat.equals("chope"))
            return "Le cours continue : ferme ton ordi quand il se retourne !";
        if (etat.equals("reussi"))
            return "Vous avez réussi à utiliser l'ordinateur !";
        return "Clique sur « Nouvelle partie » pour rejouer";
    }

    // le bandeau en haut pendant le cours
    public boolean isEnClasse()
    {
        return enClasse;
    }

    public String getTexteProf()
    {
        if (profEtat.equals("ecrit"))
            return "Le prof écrit";
        if (profEtat.equals("tourne"))
            return "Il se retourne !";
        if (profEtat.equals("regarde"))
            return "Il regarde !";
        return "Chopé !";
    }

    // vert = tranquille, orange = attention, rouge = danger
    public String getCouleurProf()
    {
        if (profEtat.equals("ecrit"))
            return "#7dff9a";
        if (profEtat.equals("tourne"))
            return "#ffc04d";
        return "#ff7b7b";
    }

    public String getTexteOrdi()
    {
        if (ordiOuvert)
            return "Chargement";
        return "Ordi fermé";
    }

    // la barre de chargement (160 px quand c'est plein)
    public int getLargeurChargement()
    {
        return (int) (160 * chargement);
    }

    public int getPourcentage()
    {
        return (int) (100 * chargement);
    }

    // ou écrire "M1" sur la plaque et "Internef" sur le panneau
    public int getPositionPlaqueM1()
    {
        return arrondir(ecranX(-140)) + 96;
    }

    public int getPositionPanneau()
    {
        return arrondir(ecranX(LONGUEUR - 30)) + 104;
    }
}
