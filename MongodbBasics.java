// Use the current synchronous driver to connect to MongoDB.
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import com.mongodb.client.MongoDatabase;
// Write operations return information about the documents they affected.
import com.mongodb.client.result.DeleteResult;
import com.mongodb.client.result.InsertManyResult;
import com.mongodb.client.result.InsertOneResult;
import com.mongodb.client.result.UpdateResult;
// Document stores field/value pairs; Bson represents a filter or update expression.
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import java.util.List;
// These builders create equality, membership, AND, and regular-expression filters.
import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.in;
import static com.mongodb.client.model.Filters.regex;
// Projection selects the fields to return; sorting orders the matching documents.
import static com.mongodb.client.model.Projections.excludeId;
import static com.mongodb.client.model.Projections.fields;
import static com.mongodb.client.model.Projections.include;
import static com.mongodb.client.model.Sorts.ascending;
// Update builders produce $set and $inc operations, optionally combined together.
import static com.mongodb.client.model.Updates.combine;
import static com.mongodb.client.model.Updates.inc;
import static com.mongodb.client.model.Updates.set;

/**
 * Basic MongoDB CRUD examples using the modern Java synchronous driver.
 * The read examples use the existing sample_restaurants.restaurants collection.
 * The write examples insert and later delete three documents in the test collection.
 *
 * @author jxie
 */
public class MongodbBasics {

    public static void main(String[] args) {
        // Use the connection string for your MongoDB deployment.
        String uri = "mongodb+srv://admin:12345@cluster0.fz8i8.mongodb.net/test";

        // Create one client for all examples. It closes automatically at the end of this block.
        try (MongoClient client = MongoClients.create(uri)) {
            // These calls obtain handles; they do not immediately create databases or collections.
            // Select this database even though the connection string ends with /test.
            MongoDatabase database = client.getDatabase("sample_restaurants");
            MongoCollection<Document> test = database.getCollection("test");
            MongoCollection<Document> restaurants = database.getCollection("restaurants");

            System.out.println("\n--- 1. Insert one document ---");

            // A Document is a set of field/value pairs, similar to a JSON object.
            Document student = new Document("name", "Xie")
                    .append("age", 21) // Store age as a number, not the string "21".
                    .append("major", "Computer Science");
            // insertOne writes to the server and creates the test collection if it is missing.
            InsertOneResult inserted = test.insertOne(student);
            // Because we omitted _id, the driver generated an ObjectId and added it to student.
            ObjectId studentId = student.getObjectId("_id");
            System.out.println("Inserted _id: " + inserted.getInsertedId());

            System.out.println("\n--- 2. Insert several documents ---");

            // Each Document is a separate record; append adds another field to that record.
            Document student2 = new Document("name", "Alice")
                    .append("age", 20).append("major", "Mathematics");
            Document student3 = new Document("name", "Ben")
                    .append("age", 22).append("major", "Computer Science");
            // List.of groups the two records into the batch passed to insertMany.
            InsertManyResult batch = test.insertMany(List.of(student2, student3));
            System.out.println("Number inserted: " + batch.getInsertedIds().size());
            // Save the generated IDs so later writes affect only the documents inserted here.
            ObjectId student2Id = student2.getObjectId("_id");
            ObjectId student3Id = student3.getObjectId("_id");

            System.out.println("\n--- 3. Find one restaurant using a Document filter ---");

            // Multiple fields in an equality filter must all match: American AND Bronx.
            Document restaurantFilter = new Document("cuisine", "American")
                    .append("borough", "Bronx");
            // first() returns one matching Document, or null if there is no match.
            Document found = restaurants.find(restaurantFilter).first();
            if (found != null) { // Check for null before calling toJson().
                System.out.println(found.toJson()); // Print the document in Extended JSON format.
            } else {
                System.out.println("No match. Check that the restaurants sample data is loaded.");
            }

            System.out.println("\n--- 4. Find Chinese restaurants whose names start with M ---");

            // eq tests equality; ^M means the name must begin with uppercase M.
            Bson nameFilter = and(eq("cuisine", "Chinese"), regex("name", "^M"));
            // A cursor retrieves query results in batches instead of loading every match at once.
            try (MongoCursor<Document> cursor = restaurants.find(nameFilter)
                    .sort(ascending("name", "_id")) // _id breaks ties between identical names.
                    .iterator()) { // Begin iterating through the query results.
                while (cursor.hasNext()) { // Check whether another document is available.
                    Document restaurant = cursor.next(); // Retrieve the next document.
                    System.out.println(restaurant.toJson());
                }
            } // The cursor closes automatically, even if the loop throws an exception.

            System.out.println("\n--- 5. Projection, sorting, limit, and count ---");

            // This filter selects all Chinese restaurants, regardless of their names.
            Bson chinese = eq("cuisine", "Chinese");
            // Include only these fields and explicitly hide _id, which is included by default.
            Bson selectedFields = fields(include("name", "borough", "cuisine"), excludeId());
            try (MongoCursor<Document> cursor = restaurants.find(chinese)
                    .projection(selectedFields) // Change returned fields, not the stored documents.
                    .sort(ascending("name", "_id")) // Sort before selecting the first ten results.
                    .limit(10) // Return at most ten matching documents.
                    .iterator()) {
                while (cursor.hasNext()) {
                    System.out.println(cursor.next().toJson());
                }
            }
            // This separate query counts all matches, not just the ten printed above.
            System.out.println("Total Chinese restaurants: " + restaurants.countDocuments(chinese));

            System.out.println("\n--- 6. Update one document and read it again ---");

            // _id identifies exactly the student inserted above; names need not be unique.
            Bson studentFilter = eq("_id", studentId);
            Document before = test.find(studentFilter).first();
            if (before != null) {
                System.out.println("Before update: " + before.toJson());
                // combine puts multiple update operators into one server-side update.
                Bson changes = combine(set("major", "Data Science"), inc("age", 1));
                // $set changes the major; $inc increases age from 21 to 22.
                UpdateResult updated = test.updateOne(studentFilter, changes);
                System.out.println("Matched: " + updated.getMatchedCount()
                        + "; modified: " + updated.getModifiedCount());
                // Updating MongoDB does not refresh the Java Document previously fetched.
                Document after = test.find(studentFilter).first(); // Read the current server value.
                if (after != null) {
                    System.out.println("After update: " + after.toJson());
                }
            }

            System.out.println("\n--- 7. Update several documents ---");

            // in matches a field whose value appears in the supplied list.
            List<ObjectId> insertedIds = List.of(studentId, student2Id, student3Id);
            Bson ourStudents = in("_id", insertedIds);
            // updateMany adds active=true to all three of our students; existing rows are untouched.
            UpdateResult updatedMany = test.updateMany(ourStudents, set("active", true));
            System.out.println("Matched: " + updatedMany.getMatchedCount()
                    + "; modified: " + updatedMany.getModifiedCount());
            // Matched and modified can differ: setting an existing value again changes nothing.
            // Updates are atomic per document, not for the entire set of matching documents.

            System.out.println("\n--- 8. Delete one document, then delete several ---");

            // Delete the first student using its generated ObjectId, not a name or hex string.
            DeleteResult deletedOne = test.deleteOne(eq("_id", studentId));
            System.out.println("Deleted one: " + deletedOne.getDeletedCount());
            // Delete only the other two students inserted during this run.
            DeleteResult deletedMany = test.deleteMany(in("_id", List.of(student2Id, student3Id)));
            System.out.println("Deleted several: " + deletedMany.getDeletedCount());
            // Expected: zero of our three documents remain. Other test documents stay unchanged.
            System.out.println("Our remaining documents: " + test.countDocuments(ourStudents));
        } // Closing the client releases its connections; no separate client.close() is needed.
    }
}
