import Foundation

/// The words behind `FoodEmoji`, in the app's four languages. To teach it a food, add its name to the closest picture.
/// Write phrases without apostrophes or hyphens. Latin plurals in -s and -es are found by themselves; "*" matches any
/// ending, so never end a stem where another food begins ("вин*" is wine, grapes and a beet salad).
/// Leave a food out when no picture is close: a neutral tile is better than a wrong one.
nonisolated enum FoodEmojiWords {
    static let and: Set<Substring> = ["and", "n", "plus", "y", "e", "и", "וגם"]
    static let with: Set<Substring> = ["with", "w", "without", "con", "sin", "с", "со", "без", "עם", "ללא", "בלי", "נטול", "נטולת", "נטולי",
                                       "sabor", "בטעם", "not", "skipped", "instead", "except", "не", "вместо", "кроме", "לא", "במקום", "חוץ"]
    static let `in`: Set<Substring> = ["in", "on", "over", "en", "в", "во", "на", "под", "על"]
    static let of: Set<Substring> = ["de", "del", "al", "a", "из", "от", "של"]
    /// "Vaso de agua" is water: a measure before "de" names no food of its own.
    static let measures: Set<Substring> = ["vaso", "botella", "taza", "copa", "lata", "cucharada", "cucharadas", "cucharadita", "cucharaditas", "diente", "dientes", "chorrito"]
    static let alcoholFree = ["alcohol", "nonalcoholic", "mocktail", "virgin", "алкогол", "безалкогол", "אלכוהול"]
    /// Whole words, or stems with "*": "chicken with veggies" is not plant-based.
    static let plantBased = ["jackfruit", "quorn", "seitan", "сейтан*", "סייטן", "vegan*", "veggie", "vegetarian*", "meatless", "plantbased", "beyond", "impossible", "portobello",
                             "веган*", "вегетариан*", "растительн*", "טבעוני*", "צמחוני*", "צמחי", "צמחית", "טבעול"]
    /// Vegetarians eat eggs; for these an egg is wrong too.
    static let eggFree = ["vegan", "plantbased", "веган", "растительн", "טבעוני"]
    static let eggs: Set<String> = ["🥚", "🍳"]
    /// Pictures of meat or fish, never shown for a plant-based food.
    static let meaty: Set<String> = ["🍔", "🌭", "🥩", "🍗", "🍖", "🥓", "🍢", "🐟", "🦐", "🦀", "🦞", "🦑", "🍣"]
    static let alcoholic: Set<String> = ["🍺", "🍷", "🥂", "🥃", "🍹"]
    /// Shapes that are meat unless their name says otherwise, and what may say so.
    static let meatForms: Set<String> = ["🍔", "🌭"]
    static let replacesMeat: Set<String> = ["🫘", "🌽", "🍆", "🥦", "🍠", "🥬", "🫜", "🥕", "🥒", "🌱", "🐟", "🦐", "🦀"]

    static let all: [(emoji: String, kind: FoodEmoji.Kind, words: String)] = [
        // Known traps: names that hold another food's word and have no picture of their own.
        ("", .side, """
        salt and vinegar, pan fried, pan seared, pan roasted, soy glazed, soy marinated, egg replacer, egg substitute, beer battered, fish oil, cod liver, liver oil, cooking wine, wine gum, \
        cream of tartar, milk thistle, sour cream and onion, cheese and onion, bacon bit, head cheese, passion fruit, dragon fruit, star fruit, hamburger helper, corn syrup, corn starch, rice paper, coffee filter, yeast, levadura, дрожж*, рыбий жир, мускатн* орех*, nuez moscada, שמרים, שמן דגים, אגוז מוסקט
        """),

        // Dishes: the form wins over what is in it.
        ("🥗", .form, """
        salad, coleslaw, slaw, tabbouleh, tabouli, poke bowl, buddha bowl, ensalada, ensaladilla, салат*, винегрет*, оливье, под шубой, סלט, סלטי, סלטים, סלט ביצים, טאבולה, קולסלאו
        """),
        ("🍓", .form, "fruit salad, ensalada de fruta, macedonia, фруктовый салат, סלט פירות"),
        ("🍲", .form, """
        soup, stew, broth, chowder, bisque, gumbo, goulash, casserole, pot roast, minestrone, hot pot, hotpot, chili con carne, beef chili, turkey chili, bean chili, cholent, jambalaya, \
        sopa, caldo, guiso, estofado, cocido, potaje, puchero, pozole, gazpacho, salmorejo, sancocho, ajiaco, locro, fabada, crema de verduras, crema de calabaza, \
        суп, супа, супчик, бульон*, борщ*, щи, солянк*, окрошк*, рассольник*, уха, харчо, рагу, гуляш*, бефстроганов, жаркое, запеканк*, \
        מרק, מרקים, תבשיל, גולש, צולנט, חמין, פשטידה, קדירה, נזיד
        """),
        ("🍜", .form, "ramen, pho, лагман, noodle soup, noodle, udon, soba, pad thai, lo mein, chow mein, fideo, лапш*, доширак, рамен, אטריות, נודלס, ראמן, פד תאי, פאד תאי"),
        ("🍝", .form, """
        pasta, spaghetti, macaroni, mac and cheese, mac n cheese, mac cheese, lasagna, lasagne, penne, fettuccine, linguine, rigatoni, ravioli, gnocchi, tortellini, fusilli, \
        espagueti, macarrones, lasana, ravioles, noquis, tallarines, паста, пасты, макарон*, спагетти, лазань*, равиоли, вермишель, \
        פסטה, ספגטי, מקרוני, לזניה, רביולי, ניוקי, פנה, קנלוני
        """),
        ("🍕", .form, "pizza, calzone, pizzeta, пицц*, פיצה, פיצות, פיצת"),
        ("🍔", .form, "burger, hamburger, cheeseburger, whopper, big mac, slider, hamburguesa, бургер*, гамбургер*, чизбургер*, המבורגר, המבורגרים, בורגר, ציזבורגר"),
        ("🌭", .form, """
        hot dog, hotdog, cheese dog, chili dog, corn dog, frankfurter, bratwurst, sausage, chorizo, perro caliente, perrito caliente, salchicha, salchichon, longaniza, morcilla, \
        хот дог*, сосиск*, сардельк*, колбас*, колбаск*, נקניקיה, נקניקייה, נקניקיות, נקניק, הוט דוג, מרגז
        """),
        ("🥪", .form, """
        sandwich, grilled cheese, blt, panini, pbj, hoagie, cheesesteak, mcmuffin, bocadillo, sanduche, emparedado, torta de jamon, torta de milanesa, torta ahogada, \
        бутерброд*, сэндвич*, סנדוויץ, סנדוויצים, סנדויץ, כריך, כריכים, כריכון
        """),
        ("🌮", .form, "taco, fajita, quesadilla, tostadas de tinga, tostada de tinga, tostadas de pollo, tostada de pollo, тако, טאקו, פחיטס"),
        ("🌯", .form, "burrito, wrap, enchilada, chimichanga, буррито, בוריטו, טורטייה ממולאת, ראפ"),
        ("🫔", .form, "tamal, tamale"),
        ("🥙", .form, "shawarma, gyro, doner, souvlaki, shaurma, шаурм*, шаверм*, донер, שווארמה, שוארמה, סביח, גירוס, דונר"),
        ("🧆", .form, "falafel, фалафел*, פלאפל"),
        ("🍣", .form, "sushi, sashimi, maki, nigiri, california roll, суши, ролл, роллы, סושי, סשימי, מאקי"),
        ("🥟", .form, """
        dumpling, gyoza, potsticker, wonton, dim sum, egg roll, spring roll, crab rangoon, pierogi, pierogies, samosa, empanada, empanadilla, \
        пельмен*, вареник*, хинкал*, манты, мантов, самса, самсы, беляш*, эчпочмак*, чебурек*, пирожок, пирожки, пирожк*, גיוזה, כיסונים, כיסוני, קרפלך, קובה, קובות, אגרול, סמבוסק, אמפנדה
        """),
        ("🍛", .form, "curry, butter chicken, tikka masala, tikka, korma, dal, dahl, карри, קארי"),
        ("🥘", .form, "paella, chilaquiles, pastel de papa, pastel de choclo, stir fry, risotto, biryani, pilaf, плов*, паэль*, ризотто, פאייה, ריזוטו, מוקפץ, מוקפצת"),
        ("🍳", .form, """
        omelet, omelette, scrambled egg, fried egg, shakshuka, shakshouka, frittata, sunny side up, eggs benedict, huevos rancheros, huevos revueltos, huevo frito, huevo estrellado, \
        revuelto, tortilla de patata, tortilla de papa, tortilla espanola, tortilla francesa, яичниц*, омлет*, глазунь*, шакшук*, \
        חביתה, חביתות, חביתת, שקשוקה, ביצת עין, ביצי עין, ביצה מקושקשת, ביצים מקושקשות, מקושקשת
        """),
        ("🥞", .form, """
        pancake, crepe, blintz, hotcake, panqueque, panqueca, tortita, блин, блины, блинов, блинчик*, оладь*, сырник*, פנקייק, פנקייקים, קרפ, קרפים, בלינצס, חביתיות
        """),
        ("🧇", .form, "waffle, gofre, вафл*, ופל בלגי, וופל בלגי, וופל, ופל"),
        ("🥧", .form, "pie, quiche, tart, pot pie, пирог*, пирога, киш, פאי, קיש, טארט"),
        ("🍰", .form, """
        cake, cheesecake, tiramisu, coffee cake, pastel, tarta, bizcocho, torta, tres leches, торт, торта, торты, тортик*, пирожное, пирожные, кекс*, чизкейк*, тирамису, медовик*, наполеон, \
        עוגה, עוגת, עוגות, טירמיסו, כנאפה
        """),
        ("🧁", .form, "cupcake, muffin, magdalena, маффин*, капкейк*, מאפין, מאפינס, קאפקייק"),
        ("🍘", .form, "rice cake, rice cracker, tortita de arroz, tortitas de arroz, galleta de arroz, рисовые хлебцы, хлебц*, פריכיות, פריכית, פריכיות אורז"),
        ("🍪", .form, """
        cookie, biscuit, oreo, gingerbread, shortbread, galleta, alfajor, polvoron, печенье, печенья, печенек, печеньк*, пряник*, עוגיה, עוגייה, עוגיות, עוגית, עוגיית, ביסקוויט, ביסקוויטים, פתי בר
        """),
        ("🍩", .form, "donut, doughnut, churro, rosquilla, dona, пончик*, סופגניה, סופגנייה, סופגניות, דונאט, דונאטס"),
        ("🍨", .form, "ice cream, ice cream sandwich, gelato, sorbet, helado, мороженое, мороженого, пломбир*, גלידה, גלידת, סורבה"),
        ("🍧", .form, "shaved ice, snow cone, granizado, raspado, гранита, גרניטה, ברד"),
        ("🍦", .form, "frozen yogurt, soft serve, popsicle, paleta, эскимо, פרוזן יוגורט, ארטיק, קרטיב, גלידה אמריקאית"),
        ("🍮", .form, """
        pudding, custard, flan, creme brulee, creme caramel, panna cotta, jello, natilla, crema catalana, gelatina, arroz con leche, dulce de leche, пудинг*, желе, панна котта, \
        פודינג, מלבי, מעדן, קרם ברולה, פנקוטה, גלי, מילקי, קרמבו
        """),
        ("🥣", .form, """
        yogurt, yoghurt, cereal, oatmeal, porridge, granola, muesli, cornflakes, corn flakes, rice krispies, cheerios, overnight oats, oat, grits, cream of wheat, acai bowl, tzatziki, \
        yogur, avena, hojuelas de maiz, copos de avena, каш*, овсянк*, хлопья, мюсли, гранол*, йогурт*, сметан*, манк*, \
        יוגורט, גרנולה, דגני בוקר, דגנים, קורנפלקס, שיבולת שועל, דייסה, דייסת, קוואקר, מוזלי, שמנת חמוצה, צזיקי, אשל, אקטיביה
        """),
        ("🍫", .form, """
        protein bar, granola bar, cereal bar, energy bar, snack bar, chocolate bar, candy bar, kind bar, kit kat, snickers, twix, milk chocolate, chocolate egg, easter egg, huevo de chocolate, huevo de pascua, ביצת הפתעה, ביצת שוקולד, ביצת קינדר, kinder, hershey, \
        brownie, nutella, barrita, barra de proteina, barra energetica, chocolatina, dulce de chocolate, батончик*, шоколадн* паст*, нутелл*, брауни, \
        חטיף חלבון, חטיף שוקולד, חטיף בריאות, חטיף אנרגיה, חטיף גרנולה, פסק זמן, כיף כף, בראוניז, בראוני, נוטלה, קינדר, ממרח שוקולד, ממרח השחר, שוקולד חלב
        """),
        ("🥤", .form, """
        smoothie, shake, milkshake, protein powder, soda, coke, cola, coca cola, pepsi, sprite, fanta, dr pepper, root beer, ginger beer, ginger ale, butterbeer, soft drink, energy drink, sports drink, \
        gatorade, red bull, egg cream, чайн* гриб*, lemonade, slushie, kombucha, iced tea, batido, licuado, refresco, gaseosa, limonada, horchata, agua de jamaica, agua fresca, \
        смузи, коктейл*, кола, кока кола, пепси, газировк*, лимонад*, квас, кваса, энергетик*, \
        שייק, שייקים, מילקשייק, סמודי, קולה, קוקה קולה, ספרייט, פאנטה, לימונדה, בירה שחורה, פיוז טי, תה קר, משקה אנרגיה, סודה, משקה חלבון, גזוז
        """),
        ("🧃", .form, "juice, apple cider, jugo, zumo, сок, сока, морс, морса, компот*, кисель, нектар, מיץ, מיצים, נקטר, תירוש"),
        ("🧋", .form, "bubble tea, boba"),
        ("🧉", .form, "yerba mate, mate"),
        ("🍵", .form, "tea, matcha, chai, te, te verde, infusion, manzanilla, чай, чая, чаю, матча, תה, חליטה, חליטת, מאצה"),
        ("☕", .form, """
        coffee, latte, cappuccino, espresso, americano, macchiato, mocha, frappuccino, cold brew, hot chocolate, hot cocoa, cafe, cortado, chocolate caliente, coffee creamer, \
        кофе, капучино, латте, эспрессо, американо, раф, какао, горячий шоколад, קפה, אספרסו, קפוצינו, לאטה, הפוך, נס קפה, שוקו חם, אמריקנו, מקיאטו
        """),
        ("🥛", .form, """
        milk, простокваша, buttermilk, kefir, ayran, lassi, half and half, leche, leche condensada, молоко, молока, молоком, кефир*, ряженк*, айран, сгущенк*, \
        חלב, חלב מרוכז, קפיר, איירן, שוקו
        """),
        ("🥥", .form, "coconut milk, coconut water, coconut cream, leche de coco, agua de coco, кокосов* молоко, кокосов* вода, חלב קוקוס, מי קוקוס, קרם קוקוס"),

        // Foods.
        ("🥚", .food, "egg, huevo, clara de huevo, яйцо, яйца, яиц, яйцом, куриное яйцо, курин* яйц*, ביצה, ביצים, ביצת, ביצי, חלבון ביצה, חלבוני ביצה"),
        ("🍞", .food, """
        bread, buttermilk biscuit, cheese biscuit, sausage biscuit, chicken biscuit, breakfast biscuit, biscuits and gravy, milk bread, toast, loaf, sourdough, brioche, challah, bun, hamburger bun, burger bun, hot dog bun, sandwich bread, english muffin, dinner roll, bread crumb, garlic bread, \
        pan, pan dulce, pan tostado, tostada, хлеб*, тост, тосты, тоста, батон, батона, булка, булочк*, булки, гренк*, сухар*, \
        לחם, לחמים, לחמניה, לחמנייה, לחמניות, לחמניית, לחמניית המבורגר, לחמניות המבורגר, טוסט, טוסטים, חלה, חלות, פרוסת לחם, לחמית, לחמעגינה, פרעצל
        """),
        ("🥖", .food, "baguette, ciabatta, багет*, чиабатт*, באגט, בגט, גבטה"),
        ("🥯", .food, "bagel, bublik, бублик*, бейгл*, баранк*, сушки, בייגל, בייגלה ירושלמי"),
        ("🥨", .food, "pretzel, cracker, breadstick, galleta salada, grisin, grisines, крекер*, соломка, קרקר, קרקרים, בייגלה, בייגלך, ביסלי, גריסיני, קבוקים"),
        ("🥐", .food, """
        croissant, danish, pastry, cinnamon roll, rugelach, bureka, strudel, cruasan, medialuna, napolitana, ensaimada, круассан*, слойк*, штрудель, ватрушк*, \
        קרואסון, קרואסונים, בורקס, בורקסים, בצק עלים, רוגלך, רוגלעך, רוגלה, גחנון, מאפה, מאפים, שטרודל, שבלול קינמון, דניש
        """),
        ("🫓", .food, """
        pita, naan, flatbread, tortilla, roti, lavash, matzah, matzo, matza, arepa, pupusa, lefse, пита, питы, тортилья, тортильи, лаваш*, лепешк*, маца, хачапури, \
        פיתה, פיתות, טורטייה, טורטיה, לאפה, מלאווח, מלוואח, נאן, לחוח, מצה, מצות, פוקצה, כובאנה, סלוף
        """),
        ("🍚", .food, """
        rice, quinoa, couscous, bulgur, farro, buckwheat, arroz, рис, риса, рисом, гречк*, булгур, кускус, киноа, перловк*, ячк*, \
        אורז, קינואה, קוסקוס, בורגול, כוסמת, פתיתים, מגדרה, גריסים, פריקה
        """),
        ("🍗", .food, """
        chicken, turkey, duck, drumstick, wing, rotisserie, pollo, pavo, pechuga, muslo de pollo, alitas, pato, gallina, \
        куриц*, курин*, курочк*, индейк*, индюш*, утка, утки, цыпл*, крылышк*, наггетс*, עוף, עופות, חזה עוף, פרגית, פרגיות, הודו, כרעיים, כרעי, שוקיים, כנפיים, ברווז, פולקע, פולקה, פסטרמה הודו
        """),
        ("🥩", .food, """
        beef, meat, veal, brisket, sirloin, ribeye, jerky, pastrami, salami, pepperoni, deli meat, roast beef, chicken fried steak, bison, venison, liver, \
        carne, res, ternera, bistec, higado, asado de tira, carne asada, ropa vieja, lomo, churrasco, cecina, говяд*, говяж*, мясо, мяса, мясом, мясн*, телятин*, фарш*, печень, печени, стейк*, бифштекс*, \
        בשר, בקר, אנטריקוט, אסאדו, סינטה, פסטרמה, כבד, כבד עוף, צלי, רוסטביף, סלמי, חמוסטה בשר
        """),
        ("🍖", .food, """
        lamb, mutton, rib, goat meat, pork, carnitas, cochinita pibil, pulled pork, cordero, cerdo, lechon, costilla, chicharron, \
        баранин*, свинин*, свиной, свиная, свиные, ребрышк*, ребра, כבש, טלה, צלעות, חזיר
        """),
        ("🐟", .food, """
        fish, salmon, tuna, cod, tilapia, trout, sardine, herring, halibut, mackerel, anchovy, anchovies, sea bass, mahi mahi, snapper, lox, gefilte, fish and chips, fish cake, fish stick, crab stick, imitation crab, leche de tigre, tuna steak, \
        pescado, atun, bacalao, merluza, sardina, trucha, boqueron, boquerones, ceviche, pescadito, \
        рыб*, лосос*, семг*, тунец, тунца, тунцом, сельд*, селедк*, скумбри*, треск*, минта*, форел*, горбуш*, судак*, окун*, шпрот*, крабов* палочк*, \
        דג, דגים, דגי, סלמון, טונה, הרינג, דניס, אמנון, מושט, בקלה, סרדינים, לברק, חריימה, נסיכת הנילוס, מטיאס, גפילטע, קרפיון, פורל
        """),
        ("🦐", .food, "shrimp, коктейль из креветок, коктейль с креветками, морской коктейль, prawn, scampi, camaron, gamba, langostino, креветк*, שרימפס, שרימפסים"),
        ("🦀", .food, "crab, cangrejo, краб, краба, крабы, סרטנים"),
        ("🦞", .food, "lobster, langosta, омар, лобстер*"),
        ("🦑", .food, "calamari, squid, calamar, кальмар*, קלמארי"),
        ("🐙", .food, "octopus, pulpo, осьминог*"),
        ("🦪", .food, "oyster, clam, mussel, scallop, ostra, mejillon, almeja, устриц*, мидии, мидий"),
        ("🧀", .food, """
        cheese, cottage cheese, cream cheese, mozzarella, cheddar, parmesan, feta, halloumi, brie, gouda, ricotta, string cheese, labneh, \
        queso, колбасн* сыр*, requeson, queso crema, сыр, сыра, сыром, творог*, моцарелл*, брынз*, фета, пармезан*, сулугуни, \
        גבינה, גבינות, גבינת, קוטג, צפתית, בולגרית, מוצרלה, פרמזן, חלומי, לאבנה, ריקוטה, גאודה, עמק, פטה
        """),
        ("🫘", .food, """
        bean, butter bean, hummus, chickpea, chick pea, garbanzo, lentil, baked bean, black bean, refried bean, soybean, frijol, frijoles, alubia, judias, judias blancas, poroto, habichuela, lenteja, \
        фасол*, лобио, чечевиц*, нут, нута, хумус*, бобы, חומוס, שעועית, עדשים, עדשי, פול, גרגירי חומוס, גרגרי חומוס, חומוסים, מסבחה
        """),
        ("🫛", .food, "pea, green pea, snap pea, snow pea, green bean, string bean, edamame, guisante, arveja, chicharo, judias verdes, ejote, горох*, горошек, стручков* фасол*, אפונה, אפונים, שעועית ירוקה, אדממה, סנו פיז"),
        ("🥜", .food, """
        peanut, peanut butter, almond butter, cashew butter, nut butter, hazelnut butter, nut, almond, cashew, walnut, pecan, pistachio, hazelnut, macadamia, trail mix, mixed nut, bamba, \
        cacahuate, cacahuete, mani, mantequilla de mani, mantequilla de cacahuate, mantequilla de almendra*, crema de cacahuete, crema de cacahuate, pasta de mani, nuez, nueces, almendra, avellana, pistacho, anacardo, maranon, \
        арахис*, арахисов* паст*, арахисов* масл*, орех*, орешк*, миндал*, кешью, фисташк*, фундук*, \
        בוטנים, בוטן, חמאת בוטנים, חמאת שקדים, חמאת, אגוז, אגוזים, אגוזי, שקדים, קשיו, פיסטוק, פיסטוקים, פקאן, במבה
        """),
        ("🌰", .food, "chestnut, castana, каштан*, ערמון, ערמונים"),
        ("🌻", .food, "sunflower seed, pipas, семечк*, גרעיני חמנייה, גרעינים"),
        ("🌱", .food, "carne vegetal, hamburguesa vegetal, salchicha vegetal, tofu, tempeh, seitan, soy, soya, sprout, soja, тофу, соев*, сейтан, סויה, טופו, סייטן, נבטים"),
        ("🥔", .food, """
        potato, mashed potato, baked potato, hash brown, tater tot, latke, potato chip, papa, patata, papa rellena, pure de papa, pure de patata, tortitas de patata, \
        картоф*, картошк*, пюре, драник*, чипсы, чипсов, תפוח אדמה, תפוחי אדמה, תפודים, תפוחי האדמה, פירה, לביבות, לביבה, תפוציפס
        """),
        ("🍟", .food, "fries, french fry, french fries, papas fritas, patatas fritas, картошка фри, картофель фри, ציפס, טוגנים"),
        ("🍠", .food, "sweet potato, yam, camote, batata, boniato, батат*, בטטה, בטטות"),
        ("🍆", .food, "eggplant, egg plant, aubergine, baba ganoush, babaganoush, baba ghanoush, berenjena, баклажан*, חציל, חצילים, חצילי, באבא גנוש"),
        ("🥦", .food, "broccoli, cauliflower, brocoli, coliflor, брокколи, цветн* капуст*, ברוקולי, כרובית"),
        ("🥕", .food, "carrot, zanahoria, морков*, גזר, גזרים"),
        ("🥒", .food, "cucumber, pickle, pickled cucumber, zucchini, pepino, pepinillo, calabacin, огур*, кабачк*, кабачок, цукини, מלפפון, מלפפונים, חמוצים, קישוא, קישואים, זוקיני"),
        ("🥬", .food, """
        lettuce, cabbage, spinach, kale, collard green, green, leafy green, arugula, celery, bok choy, chard, sauerkraut, kimchi, vegetable, veggies, stuffed cabbage, grape leaf, grape leaves, dolma, долма, עלי גפן, brussels sprout, \
        lechuga, espinaca, repollo, col, acelga, apio, verdura, nopal, nopales, rucula, капуст*, шпинат*, салат латук, голубц*, овощ*, сельдере*, руккол*, \
        חסה, כרוב, תרד, ירק, ירקות, כרוב ממולא, קייל, סלרי, מנגולד, כרוב כבוש
        """),
        ("🫜", .food, "beet, beetroot, radish, turnip, remolacha, betabel, rabano, свекл*, свекольн*, редис*, редьк*, סלק, צנונית, צנוניות, צנון, לפת"),
        ("🍅", .food, "tomato, tomate, jitomate, tomato sauce, pasta sauce, marinara, ketchup, catsup, salsa de tomate, מטבוחה, помидор*, томат*, томатн* паст*, кетчуп*, עגבניה, עגבנייה, עגבניות, עגבניות שרי, קטשופ, רסק עגבניות"),
        ("🫑", .food, "bell pepper, stuffed pepper, green pepper, red pepper, pimiento, pimenton, болгарск* перец, фаршированн* перец, перцы, פלפל ממולא, פלפלים ממולאים, גמבה"),
        ("🍄", .food, "mushroom, chicken of the woods, hen of the woods, champinon, champinones, seta, hongo, гриб*, шампиньон*, опят*, פטריות, פטריה, פטרייה, שמפיניון"),
        ("🌽", .food, "corn, sweetcorn, polenta, nacho, tortilla chip, cornbread, maiz, elote, choclo, mazorca, totopo, кукуруз*, полент*, мамалыг*, תירס, פולנטה, נאצוס"),
        ("🍿", .food, "popcorn, palomitas, попкорн*, פופקורן"),
        ("🥑", .food, "avocado, guacamole, aguacate, palta, guacamol, авокадо, гуакамоле, אבוקדו, גוואקמולי"),
        ("🫒", .food, "olive, olive oil, aceituna, aceite de oliva, оливк*, маслин*, оливков* масл*, זית, זיתים, שמן זית"),
        ("🍎", .food, "apple, applesauce, apple butter, manzana, яблок*, яблоч*, תפוח, תפוחים, תפוח עץ, תפוחי עץ"),
        ("🍐", .food, "pear, quince, pera, membrillo, груш*, אגס, אגסים"),
        ("🍊", .food, "orange, citrus, citrico, цитрус*, פרי הדר, פירות הדר, הדרים, mandarin, tangerine, clementine, grapefruit, pomelo, naranja, mandarina, toronja, апельсин*, мандарин*, грейпфрут*, תפוז, תפוזים, קלמנטינה, קלמנטינות, אשכולית, אשכוליות, פומלה, פומלית"),
        ("🍌", .food, "banana, plantain, platano, banano, maduro, tostones, patacon, patacones, банан*, בננה, בננות"),
        ("🍉", .food, "watermelon, sandia, арбуз*, אבטיח"),
        ("🍈", .food, "melon, cantaloupe, honeydew, дын*, מלון"),
        ("🍇", .food, "grape, raisin, uva, pasa, виноград*, изюм*, ענבים, ענב, צימוקים"),
        ("🍓", .food, "strawberry, strawberries, raspberry, raspberries, fresa, frutilla, frambuesa, клубник*, земляник*, малин*, תות, תותים, תות שדה, פטל"),
        ("🫐", .food, "blueberry, blueberries, berries, mixed berries, blackberry, blackberries, arandano, mora, черник*, голубик*, ежевик*, смородин*, ягод*, אוכמניות, פירות יער"),
        ("🍒", .food, "cherry, cherries, cereza, guinda, вишн*, черешн*, דובדבן, דובדבנים"),
        ("🍑", .food, "peach, peaches, nectarine, apricot, durazno, melocoton, albaricoque, damasco, nectarina, персик*, абрикос*, нектарин*, кураг*, אפרסק, אפרסקים, משמש, משמשים, נקטרינה, נקטרינות"),
        ("🥭", .food, "mango, papaya, манго, папай*, מנגו, פפאיה"),
        ("🍍", .food, "pineapple, pina, ананас*, אננס"),
        ("🥥", .food, "coconut, coconut bacon, אגוז קוקוס, coco, кокос*, קוקוס"),
        ("🥝", .food, "kiwi, kiwifruit, киви, קיווי"),
        ("🌴", .food, "dates, medjool, medjool date, datil, финик*, תמר, תמרים"),
        ("🍬", .food, "candy, птичье молоко, candies, пастила, gummy, gummies, gummy bear, jelly bean, skittles, taffy, caramel, marshmallow, caramelo, gominola, dulces, конфет*, мармелад*, карамель*, ирис*, зефир*, סוכריה, סוכרייה, סוכריות, סוכריות גומי, גומי, טופי, מרשמלו"),
        ("🍭", .food, "lollipop, piruleta, леденец, леденц*, סוכריה על מקל, סוכרייה על מקל"),
        ("🍫", .food, "chocolate, cocoa, шоколад, шоколада, шоколадк*, שוקולד, שוקולדים"),

        ("🫙", .food, "vinegar, apple cider vinegar, vinagre, уксус*, яблочн* уксус*, חומץ"),

        // Side words: the picture when they stand alone, but another food in the name comes first.
        ("🥓", .side, "bacon, tocino, panceta, бекон*, сало, בייקון"),
        ("🍖", .side, "ham, jamon, ветчин*"),
        ("🍗", .side, "schnitzel, nugget, tender, шницел*, שניצל, שניצלים, שניצלונים, שניצלון, נאגטס"),
        ("🥩", .side, "steak, meatball, patty, patties, meatloaf, cutlet, milanesa, albondiga, filete, escalope, котлет*, тефтел*, зразы, фрикадел*, סטייק, קציצות, קציצה, קציצת"),
        ("🍢", .side, "kebab, kabob, skewer, shish kebab, pincho, brocheta, кебаб*, шашлык*, люля, קבב, קבבים, שיפוד, שיפודים, שיפודי, שישליק"),
        ("🥔", .side, "chip, crisps, doritos, pringles"),
        ("🫙", .side, "mayonnaise, mayo, mustard, relish, salad dressing, dressing, mostaza, mayonesa, майонез*, горчиц*, מיונז, חרדל"),
        ("🫙", .side, "sauce, duck sauce, fish sauce, oyster sauce, gravy, jam, jelly, marmalade, soy sauce, hoisin, teriyaki, salsa, aderezo, mermelada, salsa de soja, соус*, соев* соус*, подлив*, варень*, джем*, повидл*, рибна, רוטב, ריבה, ריבת, רוטב סויה"),
        ("🫙", .side, "vegetable oil, canola oil, sunflower oil, oil, aceite, aceite vegetal, aceite de girasol, растительн* масл*, подсолнечн* масл*, שמן, שמן קנולה"),
        ("🧈", .side, "butter, margarine, ghee, mantequilla, manteca, margarina, масло, масла, маслом, сливочн* масл*, маргарин*, חמאה, מרגרינה"),
        ("🥛", .side, "cream, whipped cream, heavy cream, crema, nata, сливки, сливок, сливками, שמנת, קצפת, שמנת מתוקה"),
        ("🥣", .side, "tahini, tahina, sour cream, tahin, tahine, тахин*, טחינה, granola cluster"),
        ("🍯", .side, "honey, maple syrup, pancake syrup, syrup, miel, jarabe, sirope, мед, меда, медом, сироп*, דבש, סילאן, מייפל, סירופ"),
        ("🍋", .side, "lemon, limon, лимон*, לימון, לימונים"),
        ("🍋‍🟩", .side, "lime, lima, лайм*, ליים"),
        ("🧅", .side, "onion, onion ring, scallion, shallot, leek, cebolla, puerro, лук, лука, луком, луков*, בצל, בצלים, כרישה, טבעות בצל"),
        ("🧄", .side, "garlic, ajo, чеснок*, שום"),
        ("🫚", .side, "ginger, jengibre, имбир*, זנגביל, גינגר"),
        ("🫑", .side, "pepper, перец, перца, פלפל, פלפלים"),
        ("🌶️", .side, "hot pepper, banana pepper, chili pepper, jalapeno, chile, hot sauce, sriracha, chili sauce, аджик*, харисс*, פלפל חריף, סחוג, סחוק, חריסה, אריסה"),
        ("🍲", .side, "chili"),
        ("🧂", .side, "salt, chicken salt, pimienta, black pepper, sal, соль, соли, черн* перец, מלח, פלפל שחור"),
        ("🌿", .side, "pesto, basil, parsley, cilantro, mint, dill, herb, perejil, albahaca, песто, укроп*, петрушк*, зелень, зеленью, базилик*, פסטו, פטרוזיליה, כוסברה, נענע, שמיר, בזיליקום"),
        ("🍓", .side, "fruit, fruta, фрукт*, פירות, פרי"),
        ("💧", .side, "water, sparkling water, mineral water, agua, вода, воды, водой, минералк*, מים, מי, מים מינרליים"),

        // Shown only when the name holds no other food: alcohol, and words with a second meaning ("לבנה" is labneh or "white").
        ("🧀", .lone, "לבנה, צהובה"),
        ("🥩", .lone, "asado"),
        ("🍺", .lone, "beer, lager, ale, ipa, stout, cerveza, пиво, пива, пивом, בירה, בירות"),
        ("🍷", .lone, "wine, red wine, white wine, rose wine, merlot, cabernet, sangria, vino, vino tinto, vino blanco, вино, вина, вином, глинтвейн*, יין, יינות, יין אדום, יין לבן"),
        ("🥂", .lone, "champagne, prosecco, cava, шампанск*, שמפניה, קאווה"),
        ("🥃", .lone, "whiskey, whisky, bourbon, vodka, tequila, rum, brandy, cognac, ron, водка, водки, водкой, виски, коньяк*, текил*, ויסקי, וודקה, טקילה, ערק, קוניאק"),
        ("🥃", .form, "liqueur, licor, ликер*, ликёр*, ליקר"),
        ("🍹", .lone, "cocktail, mojito, daiquiri, pina colada, spritz, мохито, קוקטייל, מוחיטו"),
    ]
}
