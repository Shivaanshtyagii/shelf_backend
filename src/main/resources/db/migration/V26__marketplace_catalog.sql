-- Campus Marketplace tab of ShelfHub_Education_Filters.xlsx.
-- Merge the duplicate study furniture category and keep calculator brands out of subcategories.
create table listings.marketplace_item (
    code text primary key,
    category text not null,
    subcategory text not null,
    item text not null,
    unique (category, subcategory, item)
);

insert into listings.marketplace_item (code, category, subcategory, item) values
    ('electronics-appliances/laptops-computers/laptops', 'Electronics & Appliances', 'Laptops & Computers', 'Laptops'),
    ('electronics-appliances/laptops-computers/desktops-monitors', 'Electronics & Appliances', 'Laptops & Computers', 'Desktops & Monitors'),
    ('electronics-appliances/laptops-computers/keyboards-mice', 'Electronics & Appliances', 'Laptops & Computers', 'Keyboards & Mice'),
    ('electronics-appliances/laptops-computers/laptop-chargers-adapters', 'Electronics & Appliances', 'Laptops & Computers', 'Laptop Chargers & Adapters'),
    ('electronics-appliances/laptops-computers/cooling-pads-stands', 'Electronics & Appliances', 'Laptops & Computers', 'Cooling Pads & Stands'),
    ('electronics-appliances/laptops-computers/external-hard-drives-ssds', 'Electronics & Appliances', 'Laptops & Computers', 'External Hard Drives & SSDs'),
    ('electronics-appliances/laptops-computers/other', 'Electronics & Appliances', 'Laptops & Computers', 'Other'),
    ('electronics-appliances/audio-wearables/wireless-earbuds-tws', 'Electronics & Appliances', 'Audio & Wearables', 'Wireless Earbuds & TWS'),
    ('electronics-appliances/audio-wearables/headphones-headsets', 'Electronics & Appliances', 'Audio & Wearables', 'Headphones & Headsets'),
    ('electronics-appliances/audio-wearables/bluetooth-speakers', 'Electronics & Appliances', 'Audio & Wearables', 'Bluetooth Speakers'),
    ('electronics-appliances/audio-wearables/smartwatches-fitness-bands', 'Electronics & Appliances', 'Audio & Wearables', 'Smartwatches & Fitness Bands'),
    ('electronics-appliances/audio-wearables/microphones-webcams', 'Electronics & Appliances', 'Audio & Wearables', 'Microphones & Webcams'),
    ('electronics-appliances/audio-wearables/other', 'Electronics & Appliances', 'Audio & Wearables', 'Other'),
    ('electronics-appliances/cameras-gaming/dslr-action-cameras', 'Electronics & Appliances', 'Cameras & Gaming', 'DSLR & Action Cameras'),
    ('electronics-appliances/cameras-gaming/tripods-ring-lights', 'Electronics & Appliances', 'Cameras & Gaming', 'Tripods & Ring Lights'),
    ('electronics-appliances/cameras-gaming/gaming-consoles-controllers', 'Electronics & Appliances', 'Cameras & Gaming', 'Gaming Consoles & Controllers'),
    ('electronics-appliances/cameras-gaming/graphic-tablets-stylus', 'Electronics & Appliances', 'Cameras & Gaming', 'Graphic Tablets & Stylus'),
    ('electronics-appliances/cameras-gaming/other', 'Electronics & Appliances', 'Cameras & Gaming', 'Other'),
    ('electronics-appliances/hostel-kitchen-appliances/electric-kettles', 'Electronics & Appliances', 'Hostel & Kitchen Appliances', 'Electric Kettles'),
    ('electronics-appliances/hostel-kitchen-appliances/induction-cooktops', 'Electronics & Appliances', 'Hostel & Kitchen Appliances', 'Induction Cooktops'),
    ('electronics-appliances/hostel-kitchen-appliances/mini-fridges', 'Electronics & Appliances', 'Hostel & Kitchen Appliances', 'Mini Fridges'),
    ('electronics-appliances/hostel-kitchen-appliances/table-fans-coolers', 'Electronics & Appliances', 'Hostel & Kitchen Appliances', 'Table Fans & Coolers'),
    ('electronics-appliances/hostel-kitchen-appliances/room-heaters', 'Electronics & Appliances', 'Hostel & Kitchen Appliances', 'Room Heaters'),
    ('electronics-appliances/hostel-kitchen-appliances/steam-irons', 'Electronics & Appliances', 'Hostel & Kitchen Appliances', 'Steam Irons'),
    ('electronics-appliances/hostel-kitchen-appliances/extension-boards-surge-protectors', 'Electronics & Appliances', 'Hostel & Kitchen Appliances', 'Extension Boards & Surge Protectors'),
    ('electronics-appliances/hostel-kitchen-appliances/other', 'Electronics & Appliances', 'Hostel & Kitchen Appliances', 'Other'),
    ('mobiles-tablets/smartphones/android-smartphones', 'Mobiles & Tablets', 'Smartphones', 'Android Smartphones'),
    ('mobiles-tablets/smartphones/iphones', 'Mobiles & Tablets', 'Smartphones', 'iPhones'),
    ('mobiles-tablets/smartphones/feature-backup-phones', 'Mobiles & Tablets', 'Smartphones', 'Feature / Backup Phones'),
    ('mobiles-tablets/smartphones/other', 'Mobiles & Tablets', 'Smartphones', 'Other'),
    ('mobiles-tablets/tablets-e-readers/ipads', 'Mobiles & Tablets', 'Tablets & E-Readers', 'iPads'),
    ('mobiles-tablets/tablets-e-readers/android-tablets', 'Mobiles & Tablets', 'Tablets & E-Readers', 'Android Tablets'),
    ('mobiles-tablets/tablets-e-readers/kindle-e-readers', 'Mobiles & Tablets', 'Tablets & E-Readers', 'Kindle & E-Readers'),
    ('mobiles-tablets/tablets-e-readers/other', 'Mobiles & Tablets', 'Tablets & E-Readers', 'Other'),
    ('mobiles-tablets/mobile-accessories/power-banks', 'Mobiles & Tablets', 'Mobile Accessories', 'Power Banks'),
    ('mobiles-tablets/mobile-accessories/fast-chargers-cables', 'Mobiles & Tablets', 'Mobile Accessories', 'Fast Chargers & Cables'),
    ('mobiles-tablets/mobile-accessories/phone-cases-screen-guards', 'Mobiles & Tablets', 'Mobile Accessories', 'Phone Cases & Screen Guards'),
    ('mobiles-tablets/mobile-accessories/selfie-sticks-gimbals', 'Mobiles & Tablets', 'Mobile Accessories', 'Selfie Sticks & Gimbals'),
    ('mobiles-tablets/mobile-accessories/other', 'Mobiles & Tablets', 'Mobile Accessories', 'Other'),
    ('calculators/scientific-calculators/casio-fx-82es-plus-2', 'Calculators', 'Scientific Calculators', 'Casio fx-82ES PLUS-2'),
    ('calculators/scientific-calculators/fx-991es', 'Calculators', 'Scientific Calculators', 'FX-991ES'),
    ('calculators/scientific-calculators/fx-991cw', 'Calculators', 'Scientific Calculators', 'FX-991CW'),
    ('calculators/scientific-calculators/other', 'Calculators', 'Scientific Calculators', 'Other'),
    ('lab-safety-gear/lab-wear/lab-coats', 'Lab & Safety Gear', 'Lab Wear', 'Lab Coats'),
    ('lab-safety-gear/lab-wear/safety-goggles', 'Lab & Safety Gear', 'Lab Wear', 'Safety Goggles'),
    ('lab-safety-gear/lab-wear/other', 'Lab & Safety Gear', 'Lab Wear', 'Other'),
    ('furniture-hostel-essentials/study-furniture/study-tables-laptop-desks', 'Furniture & Hostel Essentials', 'Study Furniture', 'Study Tables & Laptop Desks'),
    ('furniture-hostel-essentials/study-furniture/office-ergonomic-chairs', 'Furniture & Hostel Essentials', 'Study Furniture', 'Office & Ergonomic Chairs'),
    ('furniture-hostel-essentials/study-furniture/plastic-folding-chairs', 'Furniture & Hostel Essentials', 'Study Furniture', 'Plastic & Folding Chairs'),
    ('furniture-hostel-essentials/study-furniture/bookshelves-storage-racks', 'Furniture & Hostel Essentials', 'Study Furniture', 'Bookshelves & Storage Racks'),
    ('furniture-hostel-essentials/study-furniture/other', 'Furniture & Hostel Essentials', 'Study Furniture', 'Other'),
    ('furniture-hostel-essentials/bedding-mattresses/single-mattresses', 'Furniture & Hostel Essentials', 'Bedding & Mattresses', 'Single Mattresses'),
    ('furniture-hostel-essentials/bedding-mattresses/pillows-cushions', 'Furniture & Hostel Essentials', 'Bedding & Mattresses', 'Pillows & Cushions'),
    ('furniture-hostel-essentials/bedding-mattresses/bedsheets-blankets', 'Furniture & Hostel Essentials', 'Bedding & Mattresses', 'Bedsheets & Blankets'),
    ('furniture-hostel-essentials/bedding-mattresses/mosquito-nets', 'Furniture & Hostel Essentials', 'Bedding & Mattresses', 'Mosquito Nets'),
    ('furniture-hostel-essentials/bedding-mattresses/sleeping-bags', 'Furniture & Hostel Essentials', 'Bedding & Mattresses', 'Sleeping Bags'),
    ('furniture-hostel-essentials/bedding-mattresses/other', 'Furniture & Hostel Essentials', 'Bedding & Mattresses', 'Other'),
    ('furniture-hostel-essentials/lighting-organization/led-study-lamps', 'Furniture & Hostel Essentials', 'Lighting & Organization', 'LED Study Lamps'),
    ('furniture-hostel-essentials/lighting-organization/laundry-baskets-hangers', 'Furniture & Hostel Essentials', 'Lighting & Organization', 'Laundry Baskets & Hangers'),
    ('furniture-hostel-essentials/lighting-organization/trunks-lockable-storage-boxes', 'Furniture & Hostel Essentials', 'Lighting & Organization', 'Trunks & Lockable Storage Boxes'),
    ('furniture-hostel-essentials/lighting-organization/shoe-racks-organizers', 'Furniture & Hostel Essentials', 'Lighting & Organization', 'Shoe Racks & Organizers'),
    ('furniture-hostel-essentials/lighting-organization/other', 'Furniture & Hostel Essentials', 'Lighting & Organization', 'Other'),
    ('furniture-hostel-essentials/room-decor-utilities/curtains-floor-mats', 'Furniture & Hostel Essentials', 'Room Decor & Utilities', 'Curtains & Floor Mats'),
    ('furniture-hostel-essentials/room-decor-utilities/wall-mirrors-clocks', 'Furniture & Hostel Essentials', 'Room Decor & Utilities', 'Wall Mirrors & Clocks'),
    ('furniture-hostel-essentials/room-decor-utilities/water-dispensers-filters', 'Furniture & Hostel Essentials', 'Room Decor & Utilities', 'Water Dispensers & Filters'),
    ('furniture-hostel-essentials/room-decor-utilities/other', 'Furniture & Hostel Essentials', 'Room Decor & Utilities', 'Other'),
    ('bikes-mobility/bicycles/bicycles', 'Bikes & Mobility', 'Bicycles', 'Bicycles'),
    ('bikes-mobility/bicycles/electric-bicycles-e-bikes', 'Bikes & Mobility', 'Bicycles', 'Electric Bicycles (E-Bikes)'),
    ('bikes-mobility/bicycles/other', 'Bikes & Mobility', 'Bicycles', 'Other'),
    ('bikes-mobility/two-wheelers/scooters-mopeds', 'Bikes & Mobility', 'Two-Wheelers', 'Scooters & Mopeds'),
    ('bikes-mobility/two-wheelers/motorcycles', 'Bikes & Mobility', 'Two-Wheelers', 'Motorcycles'),
    ('bikes-mobility/two-wheelers/electric-scooters', 'Bikes & Mobility', 'Two-Wheelers', 'Electric Scooters'),
    ('bikes-mobility/two-wheelers/hoverboards-skateboards', 'Bikes & Mobility', 'Two-Wheelers', 'Hoverboards & Skateboards'),
    ('bikes-mobility/two-wheelers/other', 'Bikes & Mobility', 'Two-Wheelers', 'Other'),
    ('bikes-mobility/riding-gear-accessories/helmets', 'Bikes & Mobility', 'Riding Gear & Accessories', 'Helmets'),
    ('bikes-mobility/riding-gear-accessories/cycle-locks-chains', 'Bikes & Mobility', 'Riding Gear & Accessories', 'Cycle Locks & Chains'),
    ('bikes-mobility/riding-gear-accessories/cycle-lights-bells', 'Bikes & Mobility', 'Riding Gear & Accessories', 'Cycle Lights & Bells'),
    ('bikes-mobility/riding-gear-accessories/riding-gloves-jackets', 'Bikes & Mobility', 'Riding Gear & Accessories', 'Riding Gloves & Jackets'),
    ('bikes-mobility/riding-gear-accessories/other', 'Bikes & Mobility', 'Riding Gear & Accessories', 'Other'),
    ('fashion-accessories/apparel/formal-wear-blazers', 'Fashion & Accessories', 'Apparel', 'Formal Wear & Blazers'),
    ('fashion-accessories/apparel/hoodies-winter-jackets', 'Fashion & Accessories', 'Apparel', 'Hoodies & Winter Jackets'),
    ('fashion-accessories/apparel/casual-shirts-t-shirts', 'Fashion & Accessories', 'Apparel', 'Casual Shirts & T-Shirts'),
    ('fashion-accessories/apparel/ethnic-fest-wear', 'Fashion & Accessories', 'Apparel', 'Ethnic & Fest Wear'),
    ('fashion-accessories/apparel/other', 'Fashion & Accessories', 'Apparel', 'Other'),
    ('fashion-accessories/footwear/sneakers-casual-shoes', 'Fashion & Accessories', 'Footwear', 'Sneakers & Casual Shoes'),
    ('fashion-accessories/footwear/sports-running-shoes', 'Fashion & Accessories', 'Footwear', 'Sports & Running Shoes'),
    ('fashion-accessories/footwear/formal-shoes', 'Fashion & Accessories', 'Footwear', 'Formal Shoes'),
    ('fashion-accessories/footwear/other', 'Fashion & Accessories', 'Footwear', 'Other'),
    ('fashion-accessories/bags-accessories/laptop-backpacks', 'Fashion & Accessories', 'Bags & Accessories', 'Laptop Backpacks'),
    ('fashion-accessories/bags-accessories/duffel-bags-suitcases', 'Fashion & Accessories', 'Bags & Accessories', 'Duffel Bags & Suitcases'),
    ('fashion-accessories/bags-accessories/wristwatches-sunglasses', 'Fashion & Accessories', 'Bags & Accessories', 'Wristwatches & Sunglasses'),
    ('fashion-accessories/bags-accessories/belts-wallets', 'Fashion & Accessories', 'Bags & Accessories', 'Belts & Wallets'),
    ('fashion-accessories/bags-accessories/other', 'Fashion & Accessories', 'Bags & Accessories', 'Other'),
    ('sports-hobbies/fitness-gym/dumbbells-weight-plates', 'Sports & Hobbies', 'Fitness & Gym', 'Dumbbells & Weight Plates'),
    ('sports-hobbies/fitness-gym/yoga-mats-resistance-bands', 'Sports & Hobbies', 'Fitness & Gym', 'Yoga Mats & Resistance Bands'),
    ('sports-hobbies/fitness-gym/skipping-ropes-pull-up-bars', 'Sports & Hobbies', 'Fitness & Gym', 'Skipping Ropes & Pull-up Bars'),
    ('sports-hobbies/fitness-gym/protein-shakers-gym-bags', 'Sports & Hobbies', 'Fitness & Gym', 'Protein Shakers & Gym Bags'),
    ('sports-hobbies/fitness-gym/other', 'Sports & Hobbies', 'Fitness & Gym', 'Other'),
    ('sports-hobbies/outdoor-indoor-sports/cricket-bats-kits', 'Sports & Hobbies', 'Outdoor & Indoor Sports', 'Cricket Bats & Kits'),
    ('sports-hobbies/outdoor-indoor-sports/badminton-tennis-rackets', 'Sports & Hobbies', 'Outdoor & Indoor Sports', 'Badminton & Tennis Rackets'),
    ('sports-hobbies/outdoor-indoor-sports/footballs-basketballs', 'Sports & Hobbies', 'Outdoor & Indoor Sports', 'Footballs & Basketballs'),
    ('sports-hobbies/outdoor-indoor-sports/chess-boards-carrom-boards', 'Sports & Hobbies', 'Outdoor & Indoor Sports', 'Chess Boards & Carrom Boards'),
    ('sports-hobbies/outdoor-indoor-sports/other', 'Sports & Hobbies', 'Outdoor & Indoor Sports', 'Other'),
    ('sports-hobbies/music-instruments/acoustic-electric-guitars', 'Sports & Hobbies', 'Music & Instruments', 'Acoustic & Electric Guitars'),
    ('sports-hobbies/music-instruments/keyboards-synthesizers', 'Sports & Hobbies', 'Music & Instruments', 'Keyboards & Synthesizers'),
    ('sports-hobbies/music-instruments/ukuleles-violins', 'Sports & Hobbies', 'Music & Instruments', 'Ukuleles & Violins'),
    ('sports-hobbies/music-instruments/audio-interfaces-capo-strings', 'Sports & Hobbies', 'Music & Instruments', 'Audio Interfaces & Capo/Strings'),
    ('sports-hobbies/music-instruments/other', 'Sports & Hobbies', 'Music & Instruments', 'Other'),
    ('campus-services-accommodation/roommates-rentals/pg-hostel-room-share', 'Campus Services & Accommodation', 'Roommates & Rentals', 'PG / Hostel Room Share'),
    ('campus-services-accommodation/roommates-rentals/flatmate-wanted', 'Campus Services & Accommodation', 'Roommates & Rentals', 'Flatmate Wanted'),
    ('campus-services-accommodation/roommates-rentals/sublet-short-term-stay', 'Campus Services & Accommodation', 'Roommates & Rentals', 'Sublet / Short-Term Stay'),
    ('campus-services-accommodation/roommates-rentals/other', 'Campus Services & Accommodation', 'Roommates & Rentals', 'Other'),
    ('campus-services-accommodation/student-services/peer-tutoring-doubt-solving', 'Campus Services & Accommodation', 'Student Services', 'Peer Tutoring & Doubt Solving'),
    ('campus-services-accommodation/student-services/assignment-typing-formatting', 'Campus Services & Accommodation', 'Student Services', 'Assignment Typing & Formatting'),
    ('campus-services-accommodation/student-services/bike-laptop-repair-help', 'Campus Services & Accommodation', 'Student Services', 'Bike / Laptop Repair Help'),
    ('campus-services-accommodation/student-services/other', 'Campus Services & Accommodation', 'Student Services', 'Other'),
    ('campus-services-accommodation/events-passes/college-fest-concert-passes', 'Campus Services & Accommodation', 'Events & Passes', 'College Fest & Concert Passes'),
    ('campus-services-accommodation/events-passes/workshop-hackathon-tickets', 'Campus Services & Accommodation', 'Events & Passes', 'Workshop & Hackathon Tickets'),
    ('campus-services-accommodation/events-passes/other', 'Campus Services & Accommodation', 'Events & Passes', 'Other'),
    ('other/other/other', 'Other', 'Other', 'Other');

alter table listings.listing
    add column marketplace_item_code text references listings.marketplace_item(code),
    add column brand_model varchar(100),
    add column sale_type varchar(16),
    add constraint listing_marketplace_fields_check check (
        (scope = 'CAMPUS_MARKETPLACE' or
            (marketplace_item_code is null and brand_model is null and sale_type is null))
        and (sale_type is null or sale_type in ('FIXED_PRICE', 'NEGOTIABLE', 'GIVEAWAY'))
        and (sale_type is distinct from 'GIVEAWAY' or price_minor = 0)
        and (sale_type is null or sale_type = 'GIVEAWAY' or price_minor > 0)
    );

create index listing_marketplace_catalog on listings.listing (institution_id, marketplace_item_code)
    where scope = 'CAMPUS_MARKETPLACE' and status = 'APPROVED';

-- V18 let PostgreSQL name the original check.
do $$
declare
    constraint_name text;
begin
    select conname into strict constraint_name
    from pg_constraint
    where conrelid = 'listings.listing'::regclass
      and contype = 'c'
      and pg_get_constraintdef(oid) like '%item_condition%';
    execute format('alter table listings.listing drop constraint %I', constraint_name);
end $$;

alter table listings.listing
    add constraint listing_item_condition_check check (
        item_condition is null or (scope = 'CAMPUS_MARKETPLACE' and item_condition in
            ('NEW','LIKE_NEW','GOOD','FAIR','NEEDS_REPAIR','FOR_PARTS'))
    );

-- Supply a fallback for products outside the listed subcategories.
insert into listings.marketplace_item (code, category, subcategory, item)
select distinct split_part(code, '/', 1) || '/other/other', category, 'Other', 'Other'
from listings.marketplace_item
where category <> 'Other';
