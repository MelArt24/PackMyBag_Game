-- Run after packmybag_schema.sql in the separate game database.
BEGIN;

INSERT INTO assets (ticker, name, description, sector, risk_level, base_price_usd)
VALUES
    ('NEXA', 'Nexa Systems', 'Builds enterprise computing systems.', 'TECHNOLOGY', 'LOW', 150.00),
    ('CYBR', 'Cyberion', 'Protects corporate networks.', 'TECHNOLOGY', 'MEDIUM', 85.00),
    ('QBIT', 'Qubit Dynamics', 'Develops quantum computing hardware.', 'TECHNOLOGY', 'MEDIUM', 120.00),
    ('VRTX', 'Vertex AI', 'Trains industrial AI models.', 'TECHNOLOGY', 'HIGH', 45.00),
    ('ATLS', 'Atlas Energy', 'Operates regional power plants.', 'ENERGY', 'LOW', 95.00),
    ('SOLR', 'Solaris Power', 'Develops solar farms.', 'ENERGY', 'MEDIUM', 60.00),
    ('VOLT', 'Volt Industries', 'Manufactures grid equipment.', 'ENERGY', 'MEDIUM', 80.00),
    ('FUSN', 'Fusion Core', 'Researches fusion energy.', 'ENERGY', 'HIGH', 25.00),
    ('VITA', 'VitaCare', 'Runs outpatient clinics.', 'HEALTHCARE', 'LOW', 130.00),
    ('MEDX', 'Medix Laboratories', 'Provides diagnostic testing.', 'HEALTHCARE', 'MEDIUM', 75.00),
    ('GENX', 'Genex Pharma', 'Develops prescription medicines.', 'HEALTHCARE', 'MEDIUM', 90.00),
    ('NEUR', 'NeuroNova', 'Researches neurological treatments.', 'HEALTHCARE', 'HIGH', 35.00),
    ('CRWN', 'Crown Capital', 'Manages long-term investments.', 'FINANCE', 'LOW', 180.00),
    ('MRTN', 'Meridian Bank', 'Provides retail banking services.', 'FINANCE', 'MEDIUM', 110.00),
    ('AXIS', 'Axis Financial', 'Processes digital payments.', 'FINANCE', 'MEDIUM', 65.00),
    ('FINX', 'Finex Ventures', 'Funds early-stage fintech firms.', 'FINANCE', 'HIGH', 40.00),
    ('HBRG', 'Harbor Brands', 'Produces household essentials.', 'CONSUMER_GOODS', 'LOW', 100.00),
    ('NOVA', 'Nova Retail', 'Operates neighborhood stores.', 'CONSUMER_GOODS', 'MEDIUM', 55.00),
    ('URBN', 'Urban Goods', 'Designs home accessories.', 'CONSUMER_GOODS', 'MEDIUM', 70.00),
    ('PULS', 'Pulse Lifestyle', 'Markets fitness apparel.', 'CONSUMER_GOODS', 'HIGH', 30.00)
ON CONFLICT (ticker) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    sector = EXCLUDED.sector,
    risk_level = EXCLUDED.risk_level,
    base_price_usd = EXCLUDED.base_price_usd;

INSERT INTO achievements (code, name, description, xp_reward, icon_key)
VALUES
    ('NEW_BEGINNING', 'New Beginning', 'Start your first game.', 20, 'achievement_account_opened'),
    ('FIRST_INVESTMENT', 'First Investment', 'Buy shares for the first time.', 20, 'achievement_first_steps'),
    ('FIRST_PROFIT', 'First Profit', 'Reach at least $10,500 in equity.', 20, 'achievement_into_the_green'),
    ('FIRST_LOSS', 'First Loss', 'Fall to $9,000 in equity or less.', 20, 'achievement_reality_check'),
    ('TRADER', 'Trader', 'Reach Day 25.', 30, 'achievement_active_trader'),
    ('SURVIVOR', 'Survivor', 'Reach Day 49.', 50, 'achievement_market_veteran'),
    ('VENTURE_CAPITALIST', 'Venture Capitalist', 'Invest in your first startup.', 20, 'achievement_portfolio_builder'),
    ('SUCCESSFUL_VENTURE', 'Successful Venture', 'Get your first successful startup outcome.', 30, 'achievement_bull_rider'),
    ('GAME_COMPLETED', 'Game Completed', 'Complete all 60 days.', 50, 'achievement_patient_investor'),
    ('FIRST_VICTORY', 'First Victory', 'Win your first game.', 100, 'achievement_market_master')
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    xp_reward = EXCLUDED.xp_reward,
    icon_key = EXCLUDED.icon_key;

COMMIT;
