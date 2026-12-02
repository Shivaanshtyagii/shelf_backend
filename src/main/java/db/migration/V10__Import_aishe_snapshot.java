package db.migration;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V10__Import_aishe_snapshot extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws Exception {
        try (var stream = Objects.requireNonNull(getClass().getResourceAsStream("/catalog/aishe.tsv.gz"));
             var reader = new BufferedReader(new InputStreamReader(new GZIPInputStream(stream), StandardCharsets.UTF_8));
             var insert = context.getConnection().prepareStatement(
                     "insert into institutions.catalog_college(code,name,district,state) values (?,?,?,?)")) {
            int count = 0;
            for (String line; (line = reader.readLine()) != null;) {
                String[] fields = line.split("\\t", -1);
                for (int i = 0; i < 4; i++) insert.setString(i + 1, fields[i]);
                insert.addBatch();
                if (++count % 500 == 0) insert.executeBatch();
            }
            insert.executeBatch();
        }
    }
}
