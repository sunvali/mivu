import Foundation
import Testing
@testable import Mivu

/// One food per line, its picture first; "--" is a food with no fitting emoji, shown as the neutral plate.
struct FoodEmojiTests {
    private func check(_ table: String) -> (fitting: Int, neutral: Int) {
        var fitting = 0, neutral = 0
        for line in table.split(separator: "\n") {
            let parts = line.split(separator: " ", maxSplits: 1).map(String.init)
            let found = FoodEmoji.emoji(for: parts[1])
            #expect(found ?? "--" == parts[0], "\(parts[1])")
            if found == nil { neutral += 1 } else { fitting += 1 }
        }
        return (fitting, neutral)
    }

    /// 152 foods of an ordinary week in English, Hebrew, Spanish and Russian.
    @Test func everydayFoodsGetAFittingPicture() {
        let result = check(Self.everyday)
        #expect(result == (147, 5))
    }

    /// Names that hold another food's word: plant milk, "eggplant", veggie burgers, alcohol-free drinks.
    @Test func namesThatSoundLikeAnotherFoodAreNotMistaken() { _ = check(Self.traps) }

    @Test func writingStyleDoesNotChangeThePicture() {
        for name in ["EGGS", " eggs ", "Eggs (2)", "2 eggs", "eggs, boiled", "הביצים"] { #expect(FoodEmoji.emoji(for: name) == "🥚", "\(name)") }
        for name in ["קוטג'", "קוטג׳", "קוטג’ 5%", "קוטג"] { #expect(FoodEmoji.emoji(for: name) == "🧀", "\(name)") }
        for name in ["", "  ", "---", "123", "🍕"] { #expect(FoodEmoji.emoji(for: name) == nil, "\(name)") }
    }

    /// A phrase listed under two pictures would depend on the order of the table.
    @Test func everyPhraseHasOnePictureAndEveryPictureIsOneCharacter() {
        var seen: [String: String] = [:]
        for entry in FoodEmojiWords.all {
            #expect(entry.emoji.count <= 1)
            for phrase in entry.words.split(whereSeparator: { $0 == "," || $0.isNewline }).map({ $0.trimmingCharacters(in: .whitespaces) }) where !phrase.isEmpty {
                #expect(seen.updateValue(entry.emoji, forKey: phrase) == nil, "\(phrase)")
            }
        }
    }

    private func meal(_ foods: [String], title: String? = nil, note: String = "") -> MealReadModel {
        MealReadModel(id: UUID(), dayID: UUID(), capturedAt: .now, eatenAt: .now, revision: foods.isEmpty ? 0 : 1, timePrecision: nil, timeZoneID: nil,
                      items: foods.map { FoodItem(name: $0, nutrition: NutritionValues(), provenance: .user) },
                      submissions: note.isEmpty ? [] : [MealSubmission(baseRevision: 0, text: note, photoIDs: [], reviewFirst: false, state: .captured)],
                      photos: [], title: title.map { MealTitle(text: $0, foods: foods) })
    }

    @Test func aMealShowsItsNameOrItsFirstTwoFoods() {
        #expect(FoodEmoji.emojis(for: meal(["Eggs", "Toast"])) == ["🥚", "🍞"])
        #expect(FoodEmoji.emojis(for: meal(["Eggs", "Boiled egg"])) == ["🥚"])
        #expect(FoodEmoji.emojis(for: meal(["Mole poblano", "Rice", "Salad"])) == ["🍚"])
        #expect(FoodEmoji.emojis(for: meal(["Tomato", "Feta", "Cucumber"], title: "Greek salad")) == ["🥗"])
        #expect(FoodEmoji.emojis(for: meal(["שניצל", "פירה"], title: "שניצל עם פירה")) == ["🍗"])
        #expect(FoodEmoji.emojis(for: meal(["Eggs", "Toast"], title: "Breakfast plate")) == ["🥚", "🍞"])
        #expect(FoodEmoji.emojis(for: meal(["Mole poblano"])).isEmpty)
    }

    /// A meal still waiting for a connection has only the person's own words.
    @Test func aWaitingMealShowsTheFoodsInItsNote() {
        #expect(FoodEmoji.emojis(for: meal([], note: "Two eggs and toast")) == ["🥚", "🍞"])
        #expect(FoodEmoji.emojis(for: meal([], note: "אכלתי שתי ביצים וטוסט")) == ["🥚", "🍞"])
        #expect(FoodEmoji.emojis(for: meal([], note: "Desayuné huevos con pan y café")) == ["🥚", "☕"])
        #expect(FoodEmoji.emojis(for: meal([], note: "На завтрак два яйца и тост")) == ["🥚", "🍞"])
        #expect(FoodEmoji.emojis(for: meal([], note: "Eggs, salt, toast and water")) == ["🥚", "🍞"])
        #expect(FoodEmoji.emojis(for: meal([], note: "No bacon, just eggs")) == ["🥚"])
        #expect(FoodEmoji.emojis(for: meal([], note: "Pizza instead of burger")) == ["🍕"])
        #expect(FoodEmoji.emojis(for: meal([], note: "Leftovers from yesterday")).isEmpty)
        #expect(FoodEmoji.emojis(for: meal([])).isEmpty)
    }

    private static let everyday = """
        🥯 Bagel with cream cheese
        🍔 Cheeseburger
        🍟 French fries
        🥗 Caesar salad
        🍗 Buffalo wings
        🍝 Mac and cheese
        🥩 Meatloaf
        🍲 Pot roast
        🥪 Turkey sandwich
        🥪 BLT
        🐟 Tuna melt
        🍲 Clam chowder
        🍲 Chili con carne
        🌽 Corn on the cob
        🥔 Baked potato
        🍟 Sweet potato fries
        🥗 Coleslaw
        🫛 Green beans
        🥦 Broccoli florets
        🥕 Baby carrots
        🥧 Apple pie
        🍫 Brownie
        🍪 Chocolate chip cookie
        🍩 Glazed donut
        🥐 Cinnamon roll
        🧁 Blueberry muffin
        🍫 Granola bar
        🥪 Peanut butter and jelly sandwich
        🍲 Cream of tomato soup
        ☕ Iced coffee
        🥤 Diet soda
        🥤 Lemonade
        🥤 Protein shake
        🥤 Sports drink
        🍈 Honeydew melon
        🍇 Grapes
        🍉 Watermelon
        🍓 Raspberries
        🍈 Cantaloupe
        🫙 Ranch dressing
        🍅 Ketchup
        🫙 Yellow mustard
        🫙 Barbecue sauce
        🍕 Pepperoni pizza
        🌭 Hot dog with relish
        🥪 Pulled pork sandwich
        🥗 Greek salad
        🥗 Cobb salad
        🍗 Rotisserie chicken thigh
        🥔 Kettle chips
        🍳 שקשוקה
        🫘 חומוס
        🧆 פלאפל בפיתה
        🥙 שווארמה עוף
        🥙 סביח
        🧀 לבנה
        🥜 במבה
        🥨 ביסלי
        🧀 קוטג' 5%
        -- חלבה
        🥣 טחינה גולמית
        🥗 סלט ישראלי
        🫓 מלוואח
        🥟 קובה מבושלת
        🥐 בורקס גבינה
        🧀 גבינה בולגרית
        🧀 לאבנה
        🍮 מלבי
        🫓 פיתה מלאה
        🍞 לחמניית המבורגר
        🍳 חביתה עם ירק
        🥣 שמנת חמוצה
        🫒 זיתים ירוקים
        🥚 ביצה קשה
        🥒 מלפפון חמוץ
        ☕ קפה הפוך
        🧃 מיץ תפוזים סחוט
        🍚 אורז מאודה
        🐟 דג אמנון בתנור
        🍲 מרק עדשים
        🥐 ג'חנון
        🥩 ממולאים בשר
        🍚 קוסקוס עם ירקות
        🍩 סופגניה
        🥐 רוגלך
        🥯 בייגל שומשום
        -- חלווה
        🍧 גרניטה לימון
        -- אפרסמון
        🥬 ירקות קלויים בתנור
        🍝 פסטה ברוטב עגבניות
        🍗 שניצל עוף
        🍳 Tortilla de patatas
        🍚 Arroz con pollo
        🍞 Pan con tomate
        ☕ Café con leche
        🥟 Empanada de carne
        🫓 Pupusas de queso
        🐟 Ceviche de camarón
        🍲 Gazpacho
        🍖 Croquetas de jamón
        🥘 Chilaquiles verdes
        🫘 Frijoles negros
        🍌 Plátanos fritos
        🍲 Sopa de lentejas
        🍖 Cochinita pibil
        🍩 Churros con chocolate
        -- Mole poblano
        🍌 Patacones
        🍳 Huevos rancheros
        🍖 Jamón serrano
        🧀 Queso manchego
        🥤 Horchata
        🥑 Aguacate
        🍲 Crema de calabaza
        🫓 Arepas de queso
        🍗 Pollo a la plancha
        🍊 Mandarinas
        🍮 Dulce de leche
        🍲 Sopa de tortilla
        🫔 Tamales de cerdo
        🍲 Caldo de pollo
        🥞 Блины со сметаной
        🍲 Борщ
        🥟 Пельмени
        🥗 Оливье
        🥞 Сырники
        🥣 Овсяная каша на молоке
        🍲 Щи
        🥬 Голубцы
        🥩 Котлета по-киевски
        🥗 Селёдка под шубой
        🥟 Вареники с картошкой
        🧃 Компот из сухофруктов
        🥤 Квас
        🥛 Кефир
        🍲 Творожная запеканка
        🥛 Ряженка
        🍲 Солянка
        🍲 Окрошка
        🥟 Пирожки с капустой
        -- Холодец
        🥔 Драники
        🥣 Манная каша
        🥐 Ватрушка с творогом
        🧃 Кисель
        🥘 Плов
        🍜 Лагман
        🫓 Хачапури по-аджарски
        🍄 Маринованные грибы
        🥩 Зразы с грибами
        🐟 Печень трески
        """

    private static let traps = """
        🥬 Морская капуста
        🧂 Морская соль
        🐟 Морской окунь
        🐟 Морская рыба
        🐟 Тунец морской
        🧃 Клюквенный морс
        🍄 Mushroom bacon
        🍆 Eggplant bacon
        🌱 Soy bacon
        🌱 Jackfruit pulled pork
        🌱 Seitan ribs
        🌱 Quorn sausages
        🌱 Vegan eggs
        🌱 Vegan egg scramble
        🍳 Vegetarian omelette
        🥩 Бекон из говядины
        🥩 Говяжий бекон
        🍗 Бекон из индейки
        🍗 Ветчина из индейки
        🍖 בייקון טלה
        🥔 Chicken flavored chips
        🥔 Bacon flavored chips
        🥔 Ham flavor chips
        -- חטיף בטעם בייקון
        🥔 Sour cream & onion chips
        🥔 Cheese and onion crisps
        🧂 Chicken salt
        🍄 Chicken of the Woods
        🫙 Duck sauce
        -- Head cheese
        🧀 Колбасный сыр
        🧀 Сыр колбасный копченый
        🥪 Torta ahogada
        🌶️ Banana peppers
        -- Passion fruit
        -- Dragon fruit
        🍓 Fruit salad
        🍊 פרי הדר
        🦐 Коктейль из креветок
        🍬 Птичье молоко
        🍆 Egg plant parm
        🥬 Stuffed grape leaves
        🥤 Чайный гриб
        🫓 Тортилья с курицей
        🐟 Imitation crab
        🍫 ביצת שוקולד
        🥩 Chicken fried steak
        🥓 Bacon
        🍖 Ham
        🥓 Bacon and eggs
        🥨 No salt crackers
        🍨 No sugar added ice cream
        🫘 Butter beans
        -- Рыбий жир
        🍵 Зеленый чай
        🥛 Almond milk
        🥛 Oat milk, unsweetened
        🥛 Soy milk
        🥛 חלב שקדים
        🥛 חלב סויה
        🥛 Leche de almendras
        🥛 Овсяное молоко
        🥛 Молоко соевое
        🍆 Eggplant
        🍆 חצילים קלויים
        🍆 Berenjena asada
        🥜 Peanut butter
        🥜 חמאת בוטנים
        🥜 Mantequilla de maní
        🥜 Арахисовая паста
        🍎 Apple butter
        🥜 Almond butter
        🥬 Butter lettuce
        🍲 Butternut squash soup
        -- Butternut squash
        🌱 Veggie burger
        🌱 Vegan hot dog
        🫘 Black bean burger
        🌱 Beyond Burger
        🌱 Beyond Meat sausage
        🌱 Meat-free burger
        🌱 Plant-based burger patty
        🌱 המבורגר צמחי
        🌱 המבורגר טבעוני
        🌽 שניצל תירס
        🌱 שניצל טבעול
        🌱 שניצל סויה
        🫘 קציצות עדשים
        🥬 קציצות ירק
        🫘 קציצות מעדשים
        🌱 Hamburguesa vegetal
        🫘 Hamburguesa de lentejas
        🌱 Вегетарианский бургер
        🫘 Котлеты из чечевицы
        🥬 Овощные котлеты
        🥦 Cauliflower steak
        🍗 Turkey bacon
        🥩 Beef bacon
        🌱 Vegan bacon
        🍗 Turkey ham
        🌭 Chicken sausage
        🌱 Tofu scramble
        🥤 Root beer
        🥤 Ginger ale
        🥤 Non-alcoholic beer
        🥤 Alcohol-free wine
        🥤 Beer 0.0%
        🥤 בירה ללא אלכוהול
        🍺 בירה לבנה
        🥤 Cerveza sin alcohol
        🥤 Безалкогольное пиво
        🫙 Red wine vinegar
        🫙 Balsamic vinegar
        🫙 חומץ יין
        🫙 Винный уксус
        🥗 Винегрет
        🍇 Виноград
        🫙 Wine sauce
        🐟 Beer-battered cod
        🍲 Beef stew in red wine
        🍨 Rum raisin ice cream
        🍞 Beer bread
        🥤 Virgin mojito
        🧃 Grape juice
        🍞 Hamburger bun
        🍞 Hot dog bun
        🍜 Egg noodles
        🥟 Egg roll
        🍚 Egg fried rice
        🫙 Egg-free mayonnaise
        🍫 Chocolate egg
        🍞 Gluten-free bread
        🍪 Sugar-free cookies
        🥛 Fat-free milk
        🥚 Free-range eggs
        🥪 Ham and cheese sandwich
        🍗 Chicken and rice
        🍗 Schnitzel and rice
        🍗 Lemon and herb chicken
        🍗 Lemon chicken
        🍗 Honey garlic chicken
        🍞 Garlic bread
        🍛 Butter chicken
        🥥 Coconut water
        🥥 Coconut milk
        🍉 Watermelon
        💧 Water
        🍕 Pineapple pizza
        🍊 Grapefruit
        🍅 Grape tomatoes
        🍅 Cherry tomatoes
        🥤 Dr Pepper
        🧂 Black pepper
        🫑 Bell pepper
        ☕ Hot chocolate
        🍫 Milk chocolate
        🥛 Chocolate milk
        🧀 Cream cheese
        🍲 Cream of mushroom soup
        🫙 Fish sauce
        🐟 Fish and chips
        🍗 Chicken with veggies
        🍗 Pollo con vegetales
        🫙 Soy sauce
        🐟 Soy-glazed salmon
        🍖 Pork with plantains
        🐟 Salmon burger
        🐟 Fish sticks
        🐟 Tuna steak
        🐟 Tuna in water
        🐟 Salmon steak
        🍬 Jelly beans
        🍰 Coffee cake
        🌭 Corn dog
        🥩 Corned beef
        🥣 Corn flakes
        🍘 Rice cakes
        🍘 פריכיות אורז
        🥔 תפוחי אדמה
        🥔 תפוח אדמה אפוי
        🍎 תפוחים
        💧 מים
        🍟 Картофель фри
        🧈 Масло сливочное
        🫒 Оливковое масло
        🧈 Масло
        🥚 Яйцо куриное
        🍲 Куриный суп
        🍪 Печенье овсяное
        🍗 Печень куриная
        🧃 Сок яблочный
        🥣 Йогурт клубничный
        🌭 Сырокопчёная колбаса
        🍞 Pan de ajo
        🌱 Pan-fried tofu
        🥚 Huevos
        🍰 Torta de chocolate
        🍎 Medium apple
        🍎 Apple (sample)
        🥨 Goldfish crackers
        🥩 Steak and eggs
        🥧 Shepherd's pie
        🌱 Impossible Whopper
        🍕 Veggie pizza
        🥩 Pepper steak
        🍔 Mushroom burger
        -- Unknown thing
        -- Meal
        🍲 Mystery stew with peanuts
        🍚 Bowl of rice
        🥑 חצי אבוקדו
        🥚 שתי ביצים
        🥚 2 eggs
        -- Cat food
        -- Date night dinner
        -- Multivitamin
        -- Pumpkin
        🫙 Cider vinegar
        -- Hard cider
        -- Gin and tonic
        """
}
