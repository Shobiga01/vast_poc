package com.adtech.poc.ssp;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;


public final class VastComposer {

    private static final String[] QUARTILE_EVENTS = {"start", "firstQuartile", "midpoint", "thirdQuartile", "complete"};

    public static String compose(List<PodAllocator.CandidateBid> winners, String requestId, String publisherId, String trackerBaseUrl) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(false);

        Document out = dbf.newDocumentBuilder().newDocument();
        Element vast = out.createElement("VAST");
        vast.setAttribute("version", "3.0");
        out.appendChild(vast);

        int seq = 1;
        for (PodAllocator.CandidateBid winner : winners) {
            Document dspDoc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(winner.bid().adm())));
            NodeList adNodes = dspDoc.getElementsByTagName("Ad");
            if (adNodes.getLength() == 0) continue;

            Element newAd = (Element) out.importNode(adNodes.item(0), true);
            newAd.setAttribute("id", "pod-slot-" + seq);
            newAd.setAttribute("sequence", String.valueOf(seq));

            injectSspTracking(out, newAd, requestId, publisherId, winner, trackerBaseUrl);

            vast.appendChild(newAd);
            seq++;
        }

        return toXmlString(out);
    }

    private static void injectSspTracking(Document out, Element ad, String requestId, String publisherId,
                                           PodAllocator.CandidateBid winner, String trackerBaseUrl) {
        String adId = "pod-slot-" + winner.bid().impid();

        NodeList trackingEventsNodes = ad.getElementsByTagName("TrackingEvents");
        Element trackingEvents;
        if (trackingEventsNodes.getLength() > 0) {
            trackingEvents = (Element) trackingEventsNodes.item(0);
        } else {
            trackingEvents = out.createElement("TrackingEvents");
            NodeList linearNodes = ad.getElementsByTagName("Linear");
            if (linearNodes.getLength() > 0) {
                linearNodes.item(0).appendChild(trackingEvents);
            }
        }

        for (String event : QUARTILE_EVENTS) {
            Element tracking = out.createElement("Tracking");
            tracking.setAttribute("event", event);
            tracking.appendChild(out.createCDATASection(trackerUrl(trackerBaseUrl, event, requestId, publisherId, adId, winner)));
            trackingEvents.appendChild(tracking);
        }

        
        NodeList inlineNodes = ad.getElementsByTagName("InLine");
        Element container = null;
        if (inlineNodes.getLength() > 0) {
            container = (Element) inlineNodes.item(0);
        } else {
            NodeList wrapperNodes = ad.getElementsByTagName("Wrapper");
            if (wrapperNodes.getLength() > 0) {
                container = (Element) wrapperNodes.item(0);
            }
        }

        if (container != null) {
            Element impression = out.createElement("Impression");
            impression.appendChild(out.createCDATASection(trackerUrl(trackerBaseUrl, "impression", requestId, publisherId, adId, winner)));
            container.appendChild(impression);

            Element error = out.createElement("Error");
            error.appendChild(out.createCDATASection(trackerUrl(trackerBaseUrl, "error", requestId, publisherId, adId, winner)));
            container.appendChild(error);
        }
    }

    private static String trackerUrl(String trackerBaseUrl, String event, String requestId, String publisherId, String adId, PodAllocator.CandidateBid winner) {
        return trackerBaseUrl + "/track?event=" + event
                + "&requestId=" + requestId
                + (publisherId == null ? "" : "&publisherId=" + publisherId)
                + "&adId=" + adId + "&dsp=" + winner.dspEndpoint();
    }

    private static String toXmlString(Document doc) throws Exception {
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
        t.setOutputProperty(OutputKeys.INDENT, "yes");
        StringWriter sw = new StringWriter();
        t.transform(new DOMSource(doc), new StreamResult(sw));
        return sw.toString();
    }

    private VastComposer() {}
}
