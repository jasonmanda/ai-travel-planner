-- Add an explicit geographic classification used by destination-scope filtering.
ALTER TABLE countries
    ADD COLUMN continent VARCHAR(30);

-- ISO 3166-1 alpha-2 country codes for the African continent.
-- Countries not classified here remain NULL and are excluded from Africa-only results
-- until their geographic metadata is reviewed and populated.
UPDATE countries
SET continent = 'AFRICA'
WHERE iso_code IN (
    'DZ','AO','BJ','BW','BF','BI','CV','CM','CF','TD','KM','CG','CD','CI','DJ',
    'EG','GQ','ER','SZ','ET','GA','GM','GH','GN','GW','KE','LS','LR','LY','MG',
    'MW','ML','MR','MU','MA','MZ','NA','NE','NG','RW','ST','SN','SC','SL','SO',
    'ZA','SS','SD','TZ','TG','TN','UG','ZM','ZW'
);

CREATE INDEX idx_countries_continent ON countries(continent);
