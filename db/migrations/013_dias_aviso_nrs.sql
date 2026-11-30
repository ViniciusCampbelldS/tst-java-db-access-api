-- Mantém o prazo anterior para NRs existentes e permite configurá-lo por NR.
ALTER TABLE public.nrs ADD COLUMN IF NOT EXISTS dias_aviso integer NOT NULL DEFAULT 30;
