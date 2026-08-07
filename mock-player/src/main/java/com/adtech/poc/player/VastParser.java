package com.adtech.poc.player;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses a VAST document -- a single {@code <Ad>} or a sequenced pod of
 * them, exactly what {@code VastComposer.compose()} in mock-ssp produces --
 * into a list of {@link PodAd}, ordered by the {@code sequence} attribute.
 */
public final class VastParser {

    public static List<PodAd> parse(String vastXml) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(false);
        Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(vastXml)));

        NodeList adNodes = doc.getElementsByTagName("Ad");
        List<PodAd> ads = new ArrayList<>();
        for (int i = 0; i < adNodes.getLength(); i++) {
            ads.add(parseAd((Element) adNodes.item(i)));
        }
        ads.sort(Comparator.comparingInt(PodAd::sequence));
        return ads;
    }

    private static PodAd parseAd(Element adEl) {
        String id = adEl.hasAttribute("id") ? adEl.getAttribute("id") : "unknown-ad";
        int sequence = adEl.hasAttribute("sequence") ? parseIntSafe(adEl.getAttribute("sequence"), 1) : 1;

        List<String> impressionUrls = new ArrayList<>();
        int durationSeconds = 10;
        Map<String, List<String>> trackingByEvent = new LinkedHashMap<>();

        Element container = null;
        NodeList inlineNodes = adEl.getElementsByTagName("InLine");
        if (inlineNodes.getLength() > 0) {
            container = (Element) inlineNodes.item(0);
        } else {
            NodeList wrapperNodes = adEl.getElementsByTagName("Wrapper");
            if (wrapperNodes.getLength() > 0) {
                container = (Element) wrapperNodes.item(0);
            }
        }

        if (container != null) {
            NodeList impressionNodes = container.getElementsByTagName("Impression");
            for (int i = 0; i < impressionNodes.getLength(); i++) {
                String url = text(impressionNodes.item(i));
                if (!url.isEmpty()) impressionUrls.add(url);
            }

            NodeList durationNodes = container.getElementsByTagName("Duration");
            if (durationNodes.getLength() > 0) {
                durationSeconds = parseDuration(text(durationNodes.item(0)));
            }

            NodeList trackingNodes = container.getElementsByTagName("Tracking");
            for (int i = 0; i < trackingNodes.getLength(); i++) {
                Element trackingEl = (Element) trackingNodes.item(i);
                String event = trackingEl.getAttribute("event");
                String url = text(trackingEl);
                if (event.isEmpty() || url.isEmpty()) continue;
                trackingByEvent.computeIfAbsent(event, k -> new ArrayList<>()).add(url);
            }

            NodeList errorNodes = container.getElementsByTagName("Error");
            for (int i = 0; i < errorNodes.getLength(); i++) {
                String url = text(errorNodes.item(i));
                if (!url.isEmpty()) {
                    trackingByEvent.computeIfAbsent("error", k -> new ArrayList<>()).add(url);
                }
            }
        }

        return new PodAd(id, sequence, durationSeconds, impressionUrls, trackingByEvent);
    }

    /** Text content of a node, tolerant of both plain text and CDATA sections (VAST uses both). */
    private static String text(Node node) {
        String content = node.getTextContent();
        return content == null ? "" : content.trim();
    }

    /** VAST Duration is HH:MM:SS(.mmm) -> whole seconds. Falls back to 10s if missing/unparseable. */
    private static int parseDuration(String hhmmss) {
        if (hhmmss == null || hhmmss.isEmpty()) return 10;
        String[] parts = hhmmss.split(":");
        if (parts.length != 3) return 10;
        try {
            int hours = Integer.parseInt(parts[0].trim());
            int minutes = Integer.parseInt(parts[1].trim());
            double seconds = Double.parseDouble(parts[2].trim());
            return hours * 3600 + minutes * 60 + (int) seconds;
        } catch (NumberFormatException e) {
            return 10;
        }
    }

    private static int parseIntSafe(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private VastParser() {
    }
}
