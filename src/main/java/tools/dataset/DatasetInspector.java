package tools.dataset;

import java.nio.file.Path;

public final class DatasetInspector {
    private DatasetInspector() {
    }

    public static void main(String[] args) throws Exception {
        DatasetCliArgs cli = DatasetCliArgs.parse(args);
        Path input = cli.requirePath("input");
        Path out = cli.getPath("out", null);

        DatasetInspectorCore inspector = new DatasetInspectorCore();
        DatasetInspectorCore.InspectionReport report = inspector.inspect(input);

        if (out != null) {
            inspector.writeReport(out, report);
            System.out.println("report: " + out);
        }
        System.out.println(DatasetInspectorCore.humanSummary(report));
    }
}
