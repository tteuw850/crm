'use client';

import { useEffect, useRef, useState, type FormEvent } from 'react';
import Link from 'next/link';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from '@/components/ui/card';
import { Eye, EyeSlash, CircleNotch, CheckCircle } from '@/lib/ui/icons';
import { AuthFailure, createAuthClient, type SelfView } from '@/features/login/auth-client';

const client = createAuthClient();
type Fields = { email?: string; password?: string };
const messages: Record<number, string> = {
  400: 'Dados inválidos. Confira os campos.',
  401: 'E-mail ou senha incorretos, ou sessão não confirmada.',
  403: 'Não foi possível autorizar o acesso. Verifique a sessão e tente novamente.',
  429: 'Muitas tentativas. Aguarde antes de tentar novamente.',
  503: 'Serviço de autenticação indisponível. Tente novamente mais tarde.',
};
function validate(email: string, password: string): Fields {
  const fields: Fields = {};
  if (!email.trim() || email.trim().length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) fields.email = 'Informe um e-mail válido.';
  if (!password || new TextEncoder().encode(password).length > 1024) fields.password = 'Informe a senha (até 1024 bytes).';
  return fields;
}

export function LoginForm() {
  const [show, setShow] = useState(false);
  const [fields, setFields] = useState<Fields>({});
  const [error, setError] = useState('');
  const [pending, setPending] = useState(true);
  const [retryAt, setRetryAt] = useState<number | null>(null);
  const [remaining, setRemaining] = useState(0);
  const [user, setUser] = useState<SelfView | null>(null);
  const busy = useRef(true);
  const emailRef = useRef<HTMLInputElement>(null);
  const passwordRef = useRef<HTMLInputElement>(null);
  const feedback = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (retryAt === null) return;
    const update = () => setRemaining(Math.max(0, Math.ceil((retryAt - Date.now()) / 1000)));
    update();
    const timer = setInterval(update, 1000);
    return () => clearInterval(timer);
  }, [retryAt]);
  useEffect(() => {
    let active = true;
    client.me().then(value => { if (active) setUser(value); }).catch(reason => {
      if (active && (!(reason instanceof AuthFailure) || reason.status !== 401)) {
        setError(messages[503]);
      }
    }).finally(() => {
      if (active) { busy.current = false; setPending(false); }
    });
    return () => { active = false; };
  }, []);
  useEffect(() => { if (error || user) feedback.current?.focus(); }, [error, user]);
  function fail(reason: unknown) {
    const failure = reason instanceof AuthFailure ? reason : new AuthFailure(503);
    setError(messages[failure.status] || messages[503]);
    if (failure.status === 429 && failure.retryAt !== null) {
      setRemaining(Math.max(0, Math.ceil((failure.retryAt - Date.now()) / 1000)));
      setRetryAt(failure.retryAt);
    }
  }
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy.current || (retryAt !== null && Date.now() < retryAt)) return;
    const email = emailRef.current?.value || '';
    const password = passwordRef.current?.value || '';
    const invalid = validate(email, password);
    setFields(invalid); setError('');
    if (invalid.email || invalid.password) {
      (invalid.email ? emailRef : passwordRef).current?.focus();
      return;
    }
    busy.current = true; setPending(true); setShow(false);
    try { setUser(await client.login(email.trim(), password)); }
    catch (reason) { fail(reason); }
    finally {
      if (passwordRef.current) passwordRef.current.value = '';
      busy.current = false; setPending(false);
    }
  }
  async function checkSession() {
    if (busy.current) return;
    busy.current = true; setPending(true); setError('');
    try { setUser(await client.me()); }
    catch (reason) { setUser(null); fail(reason); }
    finally { busy.current = false; setPending(false); }
  }
  async function logout() {
    if (busy.current) return;
    busy.current = true; setPending(true); setError('');
    try { await client.logout(); setUser(null); }
    catch (reason) { setUser(null); fail(reason); setError('Não foi possível confirmar o encerramento remoto da sessão.'); }
    finally { busy.current = false; setPending(false); }
  }
  const limited = remaining > 0;
  return (
    <section aria-labelledby='login-title' className='mx-auto flex w-full max-w-sm flex-col justify-center gap-6'>
      <div className='space-y-2 text-center'>
        <div aria-hidden className='mx-auto grid size-12 place-items-center rounded-md bg-accent text-lg font-semibold text-accent-foreground'>AD</div>
        <h1 id='login-title' className='text-2xl font-semibold tracking-tight'>Entrar</h1>
        <p className='text-sm text-text-muted'>CRM Atlantic Drones</p>
      </div>
      <Card>
        <CardHeader>
          <CardTitle>{user ? 'Sessão confirmada' : 'Acesso corporativo'}</CardTitle>
          <CardDescription>{user ? 'Identidade verificada pelo serviço de autenticação.' : 'Entre com suas credenciais corporativas.'}</CardDescription>
        </CardHeader>
        <CardContent className='space-y-4'>
          {user ? (
            <div className='space-y-4'>
              <div ref={feedback} tabIndex={-1} role='status' className='flex items-center gap-2 text-sm text-text'>
                <CheckCircle size={20} aria-hidden /> Sessão confirmada pelo servidor.
              </div>
              <p className='text-sm text-text-muted'>Sua sessão está ativa. Acesse o CRM para visualizar os módulos autorizados.</p>
              <Button asChild className='w-full'><Link href='/'>Acessar CRM</Link></Button>
              <Button type='button' variant='outline' disabled={pending} className='w-full' onClick={checkSession}>Verificar sessão</Button>
              <Button type='button' disabled={pending} className='w-full' onClick={logout}>Sair</Button>
            </div>
          ) : (
            <form method='post' noValidate onSubmit={submit} aria-busy={pending} className='space-y-4'>
              <div className='space-y-2'>
                <Label htmlFor='login-email'>E-mail</Label>
                <Input id='login-email' ref={emailRef} type='email' name='email' autoComplete='username' required
                  maxLength={254} disabled={pending} aria-invalid={!!fields.email} aria-describedby={fields.email ? 'login-email-error' : undefined}
                  onChange={() => setFields(old => ({ ...old, email: undefined }))} />
                {fields.email && <p id='login-email-error' className='text-sm text-error'>{fields.email}</p>}
              </div>
              <div className='space-y-2'>
                <Label htmlFor='login-password'>Senha</Label>
                <div className='relative'>
                  <Input id='login-password' ref={passwordRef} name='password' type={show ? 'text' : 'password'}
                    autoComplete='current-password' required disabled={pending} className='pr-12'
                    aria-invalid={!!fields.password} aria-describedby={fields.password ? 'login-password-error' : undefined}
                    onChange={() => setFields(old => ({ ...old, password: undefined }))} />
                  <Button type='button' variant='ghost' size='icon' className='absolute inset-y-0 right-0 h-full min-h-11'
                    aria-label={show ? 'Ocultar senha' : 'Mostrar senha'} aria-pressed={show} disabled={pending} onClick={() => setShow(value => !value)}>
                    {show ? <EyeSlash size={20} aria-hidden /> : <Eye size={20} aria-hidden />}
                  </Button>
                </div>
                {fields.password && <p id='login-password-error' className='text-sm text-error'>{fields.password}</p>}
              </div>
              {error && <div ref={feedback} tabIndex={-1} role='alert' className='rounded-md border border-error bg-error-bg p-3 text-sm text-error'>{error}</div>}
              {limited && <p className='text-sm text-text-muted'>Nova tentativa em {remaining} s.</p>}
              <Button type='submit' disabled={pending || limited} className='w-full'>
                {pending && <CircleNotch size={18} className='animate-spin' aria-hidden />}
                {pending ? 'Entrando...' : limited ? 'Aguarde' : 'Entrar'}
              </Button>
              {pending && <p role='status' className='sr-only'>Verificando credenciais e sessão.</p>}
            </form>
          )}
        </CardContent>
      </Card>
    </section>
  );
}
