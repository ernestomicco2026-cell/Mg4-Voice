import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/**
 * 1.0.0-beta.9: prova veloce durante la compilazione (build.sh), sul computer.
 * Fa passare ogni frase di prova (italiano, francese, polacco) per LangRules e Nlu, come fa l'app dopo un comando.
 * Se una classe non si inizializza (come il crash della beta.8, 108) o un'eccezione esce, la compilazione si ferma.
 * Riga del file: lingua TAB frase.
 */
public class SmokeTest {
    public static void main(String[] a) throws Exception {
        List<String> lines = Files.readAllLines(Paths.get(a[0]), StandardCharsets.UTF_8);
        com.mg4.voice.nlu.Nlu nlu = new com.mg4.voice.nlu.Nlu();
        int n = 0, bad = 0;
        for (String l : lines) {
            String[] p = l.split("\t", 2);
            if (p.length < 2) continue;
            n++;
            try {
                String it = com.mg4.voice.nlu.LangRules.toItalian(p[1], p[0]);
                nlu.parse(it);
                com.mg4.voice.nlu.Nlu.spokenDigits(it);
            } catch (Throwable e) {
                if (isStub(e)) continue;   // classi Android finte di android.jar: sul computer non si possono usare
                bad++;
                Throwable c = e;
                while (c.getCause() != null) c = c.getCause();
                System.out.println("    ERRORE [" + p[0] + "] \"" + p[1] + "\": " + c);
                if (bad >= 5) break;
            }
        }
        System.out.println("    frasi provate: " + n + (bad == 0 ? ", nessun errore" : ", errori: " + bad));
        if (bad > 0) System.exit(1);
    }

    private static boolean isStub(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause())
            if (c instanceof RuntimeException && "Stub!".equals(c.getMessage())) return true;
        return false;
    }
}
