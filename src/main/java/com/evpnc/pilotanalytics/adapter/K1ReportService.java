package com.evpnc.pilotanalytics.adapter;

import com.evpnc.pilotanalytics.domain.K1CountEngine;
import com.evpnc.pilotanalytics.domain.K1CountEngine.ChannelRow;
import com.evpnc.pilotanalytics.domain.K1CountEngine.CorridorIndex;
import com.evpnc.pilotanalytics.domain.K1CountEngine.IndexEntry;
import com.evpnc.pilotanalytics.domain.K1CountEngine.K1InputException;
import com.evpnc.pilotanalytics.domain.K1CountEngine.K1Report;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Infrastructure adapter reading corridor index JSON and channel CSVs for K1 evidence reporting.
 */
public final class K1ReportService {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private K1ReportService() {
    }

    /**
     * Checks whether arguments select offline CLI batch mode.
     *
     * @param args CLI arguments
     * @return true when {@code --k1-cli} or {@code --index} is passed
     */
    public static boolean isCliInvocation(String[] args) {
        for (String arg : args) {
            if ("--k1-cli".equals(arg) || "--index".equals(arg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Loads a {@link CorridorIndex} from JSON on disk.
     *
     * @param indexPath path to index JSON file
     * @return parsed index
     */
    public static CorridorIndex readIndex(Path indexPath) {
        JsonNode root;
        try {
            root = MAPPER.readTree(Files.readString(indexPath));
        } catch (IOException ex) {
            throw new K1InputException("unable to read index " + indexPath + ": " + ex.getMessage());
        }
        List<IndexEntry> entries = new ArrayList<>();
        for (JsonNode n : root.path("entries")) {
            List<String> families = new ArrayList<>();
            for (JsonNode f : n.path("families")) {
                families.add(f.asString(""));
            }
            entries.add(new IndexEntry(
                n.path("evse_uid").asString(""),
                n.path("max_power_kw").asDouble(0.0),
                n.path("power_type").asString(""),
                families,
                n.path("k1_evidence").asBoolean(false),
                n.path("source").asString("")
            ));
        }
        return new CorridorIndex(
            root.path("geometry_version").asString(""),
            root.path("geometry_quality").asString(""),
            entries
        );
    }

    /**
     * Executes CLI mode returning exit code {@code 0} on success or {@code 2} on invalid input.
     *
     * @param args CLI flags
     * @param errStream stderr stream
     * @return process exit code
     */
    public static int runCli(String[] args, PrintStream errStream) {
        Path indexPath = null;
        Path channelsPath = null;
        LocalDate asOf = LocalDate.now();
        Path jsonOut = null;
        Path mdOut = null;
        Double k1hMinShare = null;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--index" -> indexPath = Path.of(args[++i]);
                case "--channels" -> channelsPath = Path.of(args[++i]);
                case "--as-of" -> asOf = LocalDate.parse(args[++i]);
                case "--json-out" -> jsonOut = Path.of(args[++i]);
                case "--md-out" -> mdOut = Path.of(args[++i]);
                case "--k1h-min-share" -> k1hMinShare = Double.valueOf(args[++i]);
                default -> { }
            }
        }
        if (indexPath == null || channelsPath == null) {
            errStream.println("usage: --index <index.json> --channels <channels.csv> [--as-of YYYY-MM-DD]");
            return 2;
        }
        try {
            CorridorIndex idx = readIndex(indexPath);
            List<ChannelRow> rows = K1CountEngine.readChannels(channelsPath);
            K1Report rep = K1CountEngine.buildReport(idx, rows, asOf, k1hMinShare);
            Map<String, Object> payload = K1CountEngine.toMap(rep);
            if (jsonOut != null) {
                Files.writeString(jsonOut, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(payload));
            }
            if (mdOut != null) {
                Files.writeString(mdOut, K1CountEngine.renderMarkdown(rep, asOf));
            }
            return 0;
        } catch (K1InputException | IOException ex) {
            errStream.println("input error: " + ex.getMessage());
            return 2;
        }
    }
}
