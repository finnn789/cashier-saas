CREATE INDEX IF NOT EXISTS idx_staff_users_lower_email ON public.staff_users (lower(email));
