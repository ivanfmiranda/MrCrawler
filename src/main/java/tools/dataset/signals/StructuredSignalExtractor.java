package tools.dataset.signals;

import org.jsoup.nodes.Document;

public interface StructuredSignalExtractor {
    StructuredSignals extract(Document doc);
}

