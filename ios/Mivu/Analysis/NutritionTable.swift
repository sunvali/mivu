import Foundation
import SQLite3

/// Read-only USDA FNDDS 2021–2023 table bundled for on-device estimates; built by scripts/nutrition/build_fndds.py.
struct NutritionTable: Sendable {
    struct Food: Equatable, Sendable {
        let code: Int
        let description: String
        let per100Grams: NutritionValues
    }

    static let bundled = NutritionTable(url: Bundle.main.url(forResource: "fndds", withExtension: "sqlite"))
    let url: URL?

    /// Lowercased words of three or more letters with a plural "s" dropped, so "eggs" names "Boiled egg" and "glass" stays whole.
    static func words(_ text: String) -> Set<String> {
        Set(text.lowercased().split { !$0.isLetter }.filter { $0.count >= 3 }
            .map { $0.hasSuffix("s") && !$0.hasSuffix("ss") ? String($0.dropLast()) : String($0) })
    }

    /// Full-text matches, re-ranked so plain foods ("Apple, raw") beat dishes that mention them ("Pie, apple").
    func search(_ phrase: String, limit: Int = 5) throws -> [Food] {
        let terms = Self.words(phrase).sorted()
        guard !terms.isEmpty else { return [] }
        let query = terms.map { "\"\($0)\"" }.joined(separator: " OR ")
        let foods = try rows("""
            select f.code, f.description, f.kcal, f.carbs, f.protein, f.fat from foods_fts join foods f on f.code = foods_fts.rowid
            where foods_fts match ? order by rank limit 50
            """, query) { statement in
            Food(code: Int(sqlite3_column_int64(statement, 0)), description: String(cString: sqlite3_column_text(statement, 1)),
                 per100Grams: NutritionValues(kcal: sqlite3_column_double(statement, 2), carbs: sqlite3_column_double(statement, 3),
                                              protein: sqlite3_column_double(statement, 4), fat: sqlite3_column_double(statement, 5)))
        }
        // "toast" has to find "Bread, white, toasted".
        func stems(_ text: some StringProtocol) -> Set<String> { Set(Self.words(String(text)).map { $0.count > 4 && $0.hasSuffix("ed") ? String($0.dropLast(2)) : $0 }).subtracting(["with", "and"]) }
        let wanted = stems(phrase), lead = stems(phrase.split(separator: " ").first ?? "")
        func score(_ food: Food) -> (Int, Int, Int, Int) {
            let parts = food.description.split(separator: ",").map(stems), head = parts.first ?? []
            // A plain food is a heading or a quality of its own ("Rice, white", "Bread, rye, toasted"); inside a longer
            // name the word means another food ("Rice milk", "Melba toast").
            let plain = !head.isEmpty && head.isSubset(of: wanted) ? 2 : wanted.count == 1 && parts.contains(wanted) ? 1 : 0
            return (stems(food.description).intersection(wanted).count, plain, head.isDisjoint(with: wanted.union(lead)) ? 0 : 1, -food.description.count)
        }
        let ranked = foods.enumerated().sorted { score($0.element) != score($1.element) ? score($0.element) > score($1.element) : $0.offset < $1.offset }.map(\.element)
        // "Milk, NFS" is milk: offered skim and whole beside it, the model picked either.
        if let exact = ranked.first(where: { stems($0.description.replacing("NFS", with: "")) == wanted }) { return [exact] }
        return Array(ranked.prefix(limit))
    }

    /// Grams for one of `unit`: a portion of one that names the unit or a synonym. General "NFS" comes first, then the bare
    /// unit, then a medium one, then the closest to the usual amount, so a slice of bread is not the 10 g "snack-size".
    /// No default serving: FNDDS "Quantity not specified" is often several units (a 60 g "cookie") and measured worse than the model.
    func portionGrams(code: Int, unit: String) throws -> Double? {
        let all = try portions(code: code)
        let portions = all.filter { $0.description.hasPrefix("1 ") }, usual = all.first { $0.description == "Quantity not specified" }?.grams
        let synonyms: [String: [String]] = ["slice": ["slice", "piece"], "glass": ["glass", "cup"],
                                            "bowl": ["bowl", "cup"], "mug": ["mug", "cup"], "bar": ["bar", "piece"]]
        let unitWords = Self.words(unit), wanted = unitWords.map { Set(synonyms[$0] ?? [$0]) }
        func score(_ description: String, _ grams: Double) -> (Int, Int, Int, Int, Double) {
            // "1 cup, pieces" is a cup, not a piece.
            let words = Self.words(description), head = Self.words(String(description.prefix { $0 != "," && $0 != "(" }))
            return (wanted.count { !$0.isDisjoint(with: head) }, description.contains("NFS") ? 1 : 0,
                    words.isSubset(of: wanted.reduce([]) { $0.union($1) }) && !description.contains("(") ? 1 : 0,
                    words.isDisjoint(with: ["medium", "regular", "standard"]) ? 0 : 1, usual.map { -abs(grams - $0) } ?? -Double(description.count))
        }
        // "1 piece/slice" is a slice: a whole carrot is not 5 g.
        let matches = portions.filter { score($0.description, $0.grams).0 > 0 && !(unitWords == ["piece"] && $0.description.contains("piece/slice")) }
        return matches.max { score($0.description, $0.grams) < score($1.description, $1.grams) }?.grams
    }

    /// Grams of one whole `food`, for food people count: "two bananas" are two pieces, and the table has "1 banana", "1 fruit" or "1 medium".
    /// Only for an entry headed by the food that was named (a tostada is not a taco salad), and only near the usual amount
    /// (a piece of pie is not the whole 1,200 g one).
    func wholeGrams(_ food: Food, named name: String) throws -> Double? {
        let heading = Self.words(String(food.description.prefix { $0 != "," })), sizes: Set = ["medium", "regular"]
        guard !heading.isEmpty, heading.isSubset(of: Self.words(name)) else { return nil }
        let portions = try portions(code: food.code)
        guard let usual = portions.first(where: { $0.description == "Quantity not specified" })?.grams else { return nil }
        func rank(_ description: String, _ grams: Double) -> (Int, Double) { (Self.words(description).isDisjoint(with: sizes) ? 0 : 1, -abs(grams - usual)) }
        return portions.filter { portion in
            let words = Self.words(String(portion.description.prefix { $0 != "," && $0 != "(" }))
            return portion.description.hasPrefix("1 ") && portion.grams <= usual * 1.5 && !words.isEmpty
                && (words.isSubset(of: sizes) || !words.isDisjoint(with: heading.union(["fruit"])))
        }.max { rank($0.description, $0.grams) < rank($1.description, $1.grams) }?.grams
    }

    private func portions(code: Int) throws -> [(description: String, grams: Double)] {
        try rows("select description, grams from portions where code = ?", code) { (String(cString: sqlite3_column_text($0, 0)), sqlite3_column_double($0, 1)) }
    }

    private func rows<T>(_ sql: String, _ value: Any, _ read: (OpaquePointer) -> T) throws -> [T] {
        var connection: OpaquePointer?
        guard let url, sqlite3_open_v2(url.path, &connection, SQLITE_OPEN_READONLY, nil) == SQLITE_OK, let connection else {
            sqlite3_close(connection); throw DiaryError.persistenceFailed
        }
        defer { sqlite3_close(connection) }
        var statement: OpaquePointer?
        guard sqlite3_prepare_v2(connection, sql, -1, &statement, nil) == SQLITE_OK, let statement else { throw DiaryError.persistenceFailed }
        defer { sqlite3_finalize(statement) }
        let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
        let bound = if let text = value as? String { sqlite3_bind_text(statement, 1, text, -1, transient) }
            else { sqlite3_bind_int64(statement, 1, Int64(value as? Int ?? 0)) }
        guard bound == SQLITE_OK else { throw DiaryError.persistenceFailed }
        var result: [T] = []
        while true {
            let status = sqlite3_step(statement)
            if status == SQLITE_DONE { return result }
            guard status == SQLITE_ROW else { throw DiaryError.persistenceFailed }
            result.append(read(statement))
        }
    }
}
