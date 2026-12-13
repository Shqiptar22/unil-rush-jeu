package unil.rush.ui;

import jakarta.enterprise.context.SessionScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import org.primefaces.PrimeFaces;
import unil.rush.client.UnilRushClient;
import unil.rush.domain.DefeatCause;
import unil.rush.domain.Run;
import unil.rush.domain.RunStatus;
import unil.rush.domain.Weather;

import java.io.Serializable;
import java.util.UUID;

@SessionScoped
@Named
public class PlayBean implements Serializable {
    private static final long serialVersionUID = 1L;
    @Inject
    private UnilRushClient client;
    @Inject
    private LoginBean loginBean;

    private Run currentRun;
    private Weather weather;
    private String message;
    // le jeu (avant c'était jeu.js)
    private Jeu jeu = new Jeu();

    public Run getCurrentRun() {
        return currentRun;
    }

    public Jeu getJeu() {
        return jeu;
    }

    public Weather getWeather() {
        return weather;
    }

    public String getMessage() {
        return message;
    }

    public void newRun()
    {
        UUID playerId = loginBean.getCurrentPlayer().getPlayerID();
        Run run = client.createRun(playerId);

        if (run == null)
            message = "impossible de lancer la partie";
        else
        {
            currentRun = run;
            // météo juste pour le décor
            weather = client.getWeather();
            message = null;
            jeu.preparerJournee(currentRun, weather);
        }

    }

    public int getWarningPercent()
    {
        return ((currentRun.getWarnings()*100)/3) ;

    }

    // appelé toutes les 16 ms par le p:poll de Play.xhtml
    public void tick()
    {
        if (!jeu.isEnCourse())
            return;
        String evenement = jeu.avancer();
        if (!evenement.equals(""))
        {
            // on prévient le serveur
            if (evenement.equals("arrive"))
                dayWon();
            if (evenement.equals("obstacle"))
                warning();
            if (evenement.equals("retard"))
                late();
            if (evenement.equals("trou"))
                fell();
            // la réponse : c'est fini, nouveau jour, ou on continue (obstacle)
            if (currentRun == null || currentRun.getStatus() != RunStatus.IN_PROGRESS)
                jeu.finDePartie(currentRun);
            else if (evenement.equals("arrive"))
                jeu.preparerJournee(currentRun, weather);
            PrimeFaces.current().ajax().update("jeuForm:tableau", "jeuForm:message");
        }
        // on redessine l'écran
        PrimeFaces.current().ajax().update("jeuForm:ecran");
    }

    // appelé par le p:hotkey quand on appuie sur espace
    public void espace()
    {
        jeu.espace();
    }

    // arrivé à Internef à temps
    public void dayWon()
    {
        if (currentRun == null)
            return;
        Run run = client.nextDay(currentRun.getRunID());
        if(run == null)
            problemeServeur("impossible de passer un jour");
        else
        {
            currentRun = run;
            message = null;
        }
    }

    // touché un obstacle
    public void warning()
    {
        if (currentRun == null)
            return;
        Run run = client.addWarning(currentRun.getRunID());
        if(run == null)
            problemeServeur("impossible d'ajouter un avertissement");
        else
        {
            currentRun = run;
            message = null;
        }
    }

    // en retard
    public void late()
    {
        if (currentRun == null)
            return;
        Run run = client.lose(currentRun.getRunID(), DefeatCause.LATE);
        if(run == null)
            problemeServeur("impossible de perdre cette partie");
        else
        {
            currentRun = run;
            message = null;
        }
    }

    // tombé dans un trou
    public void fell()
    {
        if (currentRun == null)
            return;
        Run run = client.lose(currentRun.getRunID(), DefeatCause.FELL);
        if(run == null)
            problemeServeur("impossible de perdre cette partie");
        else
        {
            currentRun = run;
            message = null;
        }
    }

    public void abandon()
    {
        if (currentRun == null)
            return;
        Run run = client.abandon(currentRun.getRunID());
        if(run == null)
            problemeServeur("impossible d'abandonner cette partie");
        else
        {
            currentRun = run;
            // on relance direct une nouvelle partie
            newRun();
        }
    }

    // si le serveur connait plus la partie on l'oublie
    private void problemeServeur(String texte)
    {
        message = texte + " : relance une nouvelle partie";
        currentRun = null;
        jeu.finDePartie(null);
    }

}
