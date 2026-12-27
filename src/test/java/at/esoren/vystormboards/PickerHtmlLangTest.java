package at.esoren.vystormboards;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Every text the HTML picker asks for is a string in all 8 language files, read the way Bukkit reads YAML (1.28.0). */
class PickerHtmlLangTest {
    @Test void givenKeysUsedByTheHtmlPicker_whenReadFromEveryLanguage_thenEachIsAString() throws Exception {
        String source = Files.readString(Path.of("src/main/java/at/esoren/vystormboards/PickerHtml.java"));
        Matcher m = Pattern.compile("lang\\.plain\\(player, \"([a-z0-9.-]+)\"").matcher(source);
        List<String> keys = new ArrayList<>();
        while (m.find()) keys.add(m.group(1));
        assertTrue(keys.size() >= 7, keys.toString());
        for (String lang : List.of("en", "de", "fr", "es", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el", "it", "pt_br", "ru", "zh_cn")) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(Path.of("src/main/resources/lang/" + lang + ".yml").toFile());
            for (String key : keys) assertNotNull(yaml.getString(key), lang + " lacks " + key);
        }
    }
}
