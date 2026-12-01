// Modern synchronous MongoDB driver: connection, database, collection, and cursor.
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import com.mongodb.client.MongoDatabase;
import com.mongodb.ExplainVerbosity;

// Document holds BSON fields; Bson is the common type returned by MongoDB builders.
import org.bson.Document;
import org.bson.conversions.Bson;
import java.util.Arrays;
import com.mongodb.client.model.Indexes;

// Filter builders describe conditions; they do not execute a query themselves.
import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.elemMatch;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.gt;
import static com.mongodb.client.model.Filters.or;

// Projection builders select fields; sort builders control result order.
import static com.mongodb.client.model.Projections.excludeId;
import static com.mongodb.client.model.Projections.fields;
import static com.mongodb.client.model.Projections.include;
import static com.mongodb.client.model.Sorts.ascending;
import static com.mongodb.client.model.Sorts.descending;
import static com.mongodb.client.model.Sorts.orderBy;

// Aggregation builders create pipeline stages; accumulators summarize each group.
import static com.mongodb.client.model.Aggregates.group;
import static com.mongodb.client.model.Aggregates.limit;
import static com.mongodb.client.model.Aggregates.match;
import static com.mongodb.client.model.Aggregates.sort;
import static com.mongodb.client.model.Aggregates.unwind;
import static com.mongodb.client.model.Accumulators.avg;
import static com.mongodb.client.model.Accumulators.sum;

/**
 * Advanced examples using the existing sample_restaurants.restaurants collection.
 * Load MongoDB's restaurant sample data before running this class.
 * The examples read restaurant documents and create indexes; they do not change
 * or delete restaurant documents. Use the MongoDB Java synchronous driver 5.15.0.
 *
 * @author jxie
 */
public class MongodbAdvance {
    public static void main(String[] args) {
        // Paste your own MongoDB connection URI here.
        String uri = "mongodb+srv://admin:12345@cluster0.fz8i8.mongodb.net/test";

        // try-with-resources closes the client even if an operation fails.
        // A client manages a connection pool; reuse it throughout the program.
        try (MongoClient client = MongoClients.create(uri)) {
            // These calls obtain handles; they do not load the sample dataset.
            // Select this database even though the connection string ends with /test.
            MongoDatabase database = client.getDatabase("sample_restaurants");
            MongoCollection<Document> collection = database.getCollection("restaurants");

            // 1. Query a nested array: Chinese restaurants with at least one score > 15.
            // grades is an array of documents. The dot accesses score inside those documents.
            Bson filter = and(eq("cuisine", "Chinese"), gt("grades.score", 15));
            System.out.println("1. Chinese restaurants with at least one score > 15:");
            try (MongoCursor<Document> cursor = collection.find(filter)
                    // Include only these fields, and explicitly omit the automatically included _id.
                    .projection(fields(include("restaurant_id", "name", "grades"), excludeId()))
                    // MongoDB has no default result order; _id provides a unique tie-breaker.
                    .sort(ascending("name", "_id"))
                    .limit(5) // Return at most five matching restaurant documents.
                    .iterator()) { // Iteration executes the query and retrieves result batches.
                while (cursor.hasNext()) { // Check whether another result is available.
                    System.out.println(cursor.next().toJson()); // Read and print that document.
                }
            } // Close this cursor automatically rather than leaving server resources open.

            // 2. Combine AND and OR: cuisine must match, and either inner condition can match.
            Bson filter2 = and(eq("cuisine", "Chinese"),
                    or(gt("grades.score", 50), eq("grades.grade", "A")));
            System.out.println("\n2. Chinese restaurants with score > 50 OR grade A:");
            try (MongoCursor<Document> cursor = collection.find(filter2)
                    .projection(fields(include("name", "grades"), excludeId()))
                    .sort(ascending("name", "_id"))
                    .limit(5)
                    .iterator()) {
                while (cursor.hasNext()) {
                    System.out.println(cursor.next().toJson());
                }
            }

            // 3. Array matching: separate dotted conditions can match DIFFERENT elements.
            // For example, [{grade:"A", score:10}, {grade:"B", score:30}] matches this filter.
            Bson differentElements = and(eq("cuisine", "Chinese"),
                    eq("grades.grade", "A"), gt("grades.score", 15));
            // elemMatch requires ONE inspection to have BOTH grade A and score > 15.
            // Inside elemMatch use grade and score, because we are already inside grades.
            Bson sameElement = and(eq("cuisine", "Chinese"),
                    elemMatch("grades", and(eq("grade", "A"), gt("score", 15))));
            // countDocuments counts matching restaurants; it does not count array elements.
            System.out.println("\n3. Separate array conditions: "
                    + collection.countDocuments(differentElements));
            System.out.println("   Same array element: " + collection.countDocuments(sameElement));

            // 4. Aggregation: average American restaurants' inspection scores by borough.
            // A pipeline passes each stage's output to the next stage, in the listed order.
            // Keep only documents whose cuisine is American.
            Bson matchStage = match(eq("cuisine", "American"));

            // "$grades" is a field reference. A restaurant with three grades produces three rows.
            // By default, unwind omits a restaurant whose grades array is empty or missing.
            Bson unwindStage = unwind("$grades");

            // Group by the VALUE of borough, not the literal string "borough".
            // Each output document has _id=borough, avgScore, and inspectionCount.
            // $avg skips missing/non-numeric scores; inspectionCount still counts every inspection.
            Bson groupStage = group("$borough",
                    avg("avgScore", "$grades.score"), // Average numeric scores in each group.
                    sum("inspectionCount", 1)); // Add one for each inspection after unwind.

            // Higher inspection scores mean more violations, so this shows the highest scores first.
            // Sort by _id as a tie-breaker so repeated runs have a consistent order.
            Bson sortStage = sort(orderBy(descending("avgScore"), ascending("_id")));
            // Limit AFTER sorting to obtain the five boroughs with the highest averages.
            Bson limitStage = limit(5);

            System.out.println("\n4. Average inspection scores by borough:");
            try (MongoCursor<Document> cursor = collection.aggregate(Arrays.asList(
                    matchStage, unwindStage, groupStage, sortStage, limitStage)).iterator()) {
                while (cursor.hasNext()) {
                    System.out.println(cursor.next().toJson());
                }
            }
            // This average weights a restaurant more if it has more inspections.
            // To give restaurants equal weight, first average per restaurant, then average by borough.

            // 5. A shorter pipeline: count restaurants per cuisine WITHOUT unwinding grades.
            // No unwind means each incoming document contributes one restaurant to the count.
            System.out.println("\n5. The five cuisines with the most restaurants:");
            try (MongoCursor<Document> cursor = collection.aggregate(Arrays.asList(
                    group("$cuisine", sum("restaurantCount", 1)),
                    sort(orderBy(descending("restaurantCount"), ascending("_id"))),
                    limit(5))).iterator()) {
                while (cursor.hasNext()) {
                    System.out.println(cursor.next().toJson());
                }
            }

            // 6. Create indexes for fields used in our queries.
            // An index helps find matching records without necessarily scanning every document.
            Bson cuisineIndex = Indexes.ascending("cuisine"); // Single-field index.
            Bson compoundIndex = Indexes.ascending("cuisine", "borough"); // Ordered pair of fields.
            boolean cuisineIndexExists = false;
            boolean compoundIndexExists = false;

            // Check existing definitions first so rerunning does not remove another user's index.
            System.out.println("\n6. Existing indexes:");
            try (MongoCursor<Document> cursor = collection.listIndexes().iterator()) {
                while (cursor.hasNext()) {
                    Document index = cursor.next();
                    System.out.println(index.toJson());
                    Document keys = index.get("key", Document.class); // The indexed fields/directions.
                    if (new Document("cuisine", 1).equals(keys)) {
                        cuisineIndexExists = true;
                    }
                    // JSON comparison preserves key order; Document.equals ignores that order.
                    if (new Document("cuisine", 1).append("borough", 1).toJson().equals(keys.toJson())) {
                        compoundIndexExists = true;
                    }
                }
            }
            String createdCuisineIndex = null; // Remember only an index created by this run.
            if (!cuisineIndexExists) {
                createdCuisineIndex = collection.createIndex(cuisineIndex); // Returns its server name.
            }
            if (!compoundIndexExists) {
                collection.createIndex(compoundIndex); // MongoDB supplies a name from its keys.
            }
            // This compound index can support cuisine queries and cuisine+borough queries.
            // It is not equally useful for borough-only queries because cuisine is its leading field.
            // Indexes also use storage and add maintenance work to inserts, updates, and deletes.

            // 7. hint chooses an existing index explicitly; normally let MongoDB's planner choose.
            // Use both indexed fields so the hinted index matches this example's query.
            Bson indexedFilter = and(eq("cuisine", "Chinese"), eq("borough", "Bronx"));
            System.out.println("\n7. A query using the compound index:");
            try (MongoCursor<Document> cursor = collection.find(indexedFilter)
                    .hint(compoundIndex)
                    .projection(fields(include("name", "cuisine", "borough"), excludeId()))
                    .sort(ascending("name", "_id")) // This index does not cover the requested sort.
                    .limit(5)
                    .iterator()) {
                while (cursor.hasNext()) {
                    System.out.println(cursor.next().toJson());
                }
            } // The correct cursor is closed, fixing the original cursor2/cursor3 mix-up.

            // 8. Explain executes the query for statistics, but does not modify its documents.
            // Use the same filter, hint, sort, and limit as the preceding query.
            Document explanation = collection.find(indexedFilter).hint(compoundIndex)
                    .projection(fields(include("name", "cuisine", "borough"), excludeId()))
                    .sort(ascending("name", "_id")).limit(5)
                    .explain(ExplainVerbosity.EXECUTION_STATS);
            System.out.println("\n8. Query plan and execution statistics:\n" + explanation.toJson());
            // Look for IXSCAN, nReturned, totalKeysExamined, and totalDocsExamined.
            // A SORT stage can remain because the index covers filtering, not sorting by name.
            // Small datasets and cache effects make timing alone an unreliable comparison.

            // 9. Demonstrate dropping an index, but only if THIS run created it.
            if (createdCuisineIndex != null) {
                collection.dropIndex(createdCuisineIndex);
                System.out.println("\n9. Dropped the single-field index created in this run.");
            } else {
                System.out.println("\n9. Kept the single-field index that already existed.");
            }
            // Keep the compound index for future queries; no restaurant documents were changed.
        } // Close the client and its connection pool.
    }
}
