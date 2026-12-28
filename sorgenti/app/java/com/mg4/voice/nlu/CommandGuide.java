// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.nlu;

/**
 * Elenco dei comandi da mostrare (pagina "Comandi" nelle impostazioni e documento). Ogni sezione: titolo, poi
 * coppie {frase da dire, cosa fa}. Le frasi sono esempi: l'interprete capisce anche varianti ("mi puoi accendere
 * il clima", "accendi l'aria per favore"). Le frasi di questo elenco sono controllate dalla prova "Comprensione frasi".
 */
public final class CommandGuide {

    private CommandGuide() {}

    public static final String[][][] SECTIONS = {
            {{"Attivazione"},
                    {"Ehi MG · Hey MG · Ciao MG", "apre l'assistente (anche il tasto vocale al volante o il tocco sulla sfera)"},
                    {"grazie · basta · niente · chiudi", "chiude la conversazione"},
                    {"no, hai capito male", "dimentica l'ultima cosa imparata da sola"}},
            {{"Clima"},
                    {"accendi il clima · spegni il clima", "acceso / spento"},
                    {"metti ventuno gradi · imposta la temperatura a 22", "temperatura precisa (16-30)"},
                    {"più caldo · più freddo", "un grado su / giù"},
                    {"ho freddo · ho caldo", "alza / abbassa di un grado"},
                    {"temperatura al massimo · al minimo", "estremi"},
                    {"che temperatura c'è", "legge la temperatura impostata"},
                    {"ventola al tre · alza la ventola · abbassa la ventola", "velocità 1-11"},
                    {"ventola al massimo · al minimo", "estremi della ventola"},
                    {"aria al viso · ai piedi · al parabrezza · al viso e ai piedi", "direzione dell'aria"},
                    {"sbrinamento · spegni lo sbrinamento", "parabrezza"},
                    {"attiva il ricircolo · aria esterna", "ricircolo"},
                    {"clima automatico", "modalità AUTO"}},
            {{"Sedili, volante, luci"},
                    {"scalda il sedile · scalda il sedile del passeggero", "riscaldamento al livello 3"},
                    {"sedile al livello uno", "livello 1-3"},
                    {"spegni il sedile · spegni i sedili", "spento"},
                    {"accendi il volante riscaldato · spegni il volante", "volante riscaldato"},
                    {"accendi i fendinebbia · spegni i fendinebbia", "fendinebbia (se l'auto lo permette)"}},
            {{"Finestrini"},
                    {"apri il finestrino · chiudi il finestrino", "guidatore"},
                    {"apri il finestrino del passeggero", "passeggero"},
                    {"(serve sempre apri o chiudi)", "senza verbo chiede cosa fare, non muove nulla"}},
            {{"Audio e schermo"},
                    {"alza il volume · abbassa il volume", "volume"},
                    {"volume al massimo · al minimo", "estremi"},
                    {"muto · togli il muto", "silenzia"},
                    {"aumenta la luminosità · riduci la luminosità", "schermo"}},
            {{"Radio"},
                    {"metti la radio · spegni la radio", "radio"},
                    {"metti cento uno punto cinque", "sintonizza una frequenza FM"},
                    {"metti radio Zeta", "stazione per nome (tra quelle trovate dalla radio)"},
                    {"prossima stazione · cambia stazione · stazione precedente", "scorre le stazioni"},
                    {"stazione preferita · salva questa stazione", "preferiti"},
                    {"passa alla radio AM", "onde medie"}},
            {{"Musica"},
                    {"metti la musica · pausa", "riproduzione"},
                    {"prossima canzone · canzone precedente", "brani"},
                    {"riproduzione casuale · ripeti questa canzone", "modalità"},
                    {"metti le canzoni preferite · aggiungi questa canzone ai preferiti", "preferiti"}},
            {{"Telefono"},
                    {"chiama Mario", "cerca in rubrica e chiama"},
                    {"chiama il 3 3 3 1 2 3 4 5 6 7", "chiama un numero"},
                    {"chiamate perse · richiama l'ultimo numero", "registro chiamate"}},
            {{"Navigazione"},
                    {"naviga verso via Roma 10", "apre il navigatore con la destinazione"}},
            {{"Informazioni"},
                    {"quanta autonomia ho · quanti chilometri mi restano", "autonomia"},
                    {"a che percentuale è la batteria", "batteria"},
                    {"mostra lo stato della batteria", "apre la pagina batteria"},
                    {"apri le impostazioni", "impostazioni della radio"}},
            {{"Non disponibili su questa radio"},
                    {"rispondi · riaggancia", "usa il tasto del telefono al volante"},
                    {"metti una canzone di …", "la radio non permette la ricerca dei brani"}},
    };
}
