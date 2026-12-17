import type { Metadata } from 'next';
import Link from 'next/link';
import { LegalPage, LegalSection } from '@/components/legal/legal-page';
import { LEGAL } from '@/lib/legal';

export const metadata: Metadata = {
  title: `Termos de Uso | ${LEGAL.product}`,
  description: `Regras de uso da ${LEGAL.product}, a agenda online para psicólogas e psicólogos.`,
};

const email = (
  <a
    href={`mailto:${LEGAL.contactEmail}`}
    className="font-semibold text-brand-700 underline-offset-2 hover:underline"
  >
    {LEGAL.contactEmail}
  </a>
);

/** Texto dos termos: descreve o piloto (gratuito, por convite). Mudou o modelo de cobrança, revise aqui. */
export default function TermsPage() {
  return (
    <LegalPage
      title="Termos de Uso"
      intro={`Estes termos explicam as regras para usar a ${LEGAL.product}. Ao aceitar um convite, criar a sua senha ou usar o sistema, você declara que leu e concorda com eles. Se não concordar, não use o serviço.`}
    >
      <LegalSection title="1. O que é a Visão Psi">
        <p>
          A {LEGAL.product} é uma ferramenta online de gestão para psicólogas e psicólogos que
          atendem sozinhos: agenda, cadastro de pacientes, controle de pagamentos, página para o
          paciente pedir horário e área do paciente.
        </p>
        <p>
          A {LEGAL.product} <strong>não presta atendimento psicológico</strong>, não intermedeia a
          relação entre profissional e paciente e <strong>não é um prontuário</strong>. O
          atendimento, o sigilo e os registros profissionais são responsabilidade exclusiva do
          profissional.
        </p>
      </LegalSection>

      <LegalSection title="2. Fase de parceiros (piloto)">
        <ul className="list-disc space-y-2 pl-6">
          <li>
            Neste momento o acesso é <strong>por convite</strong>, enviado pela nossa equipe.
          </li>
          <li>
            O uso é <strong>gratuito</strong> durante o teste grátis de 30 dias, que pode ser
            estendido por nós a nosso critério.
          </li>
          <li>
            O sistema está em evolução: funcionalidades podem mudar, ser incluídas ou retiradas, e
            pode haver instabilidade. Não prometemos disponibilidade ininterrupta nesta fase.
          </li>
          <li>
            Pedimos o seu retorno sobre o que funciona e o que não funciona. O retorno é voluntário.
            Ao enviá-lo, você nos permite usar a sugestão para melhorar o produto, sem obrigação de
            pagamento nem de crédito.
          </li>
        </ul>
      </LegalSection>

      <LegalSection title="3. Cobrança no futuro">
        <p>
          Planos pagos poderão existir. Se isso acontecer, avisaremos com antecedência, por e-mail,
          com os valores e as condições. Nenhuma cobrança será feita sem que você escolha e confirme
          um plano. Ao fim do período gratuito, se você não assinar, a conta fica em modo somente
          leitura: você continua vendo os seus dados, mas não consegue alterá-los.
        </p>
      </LegalSection>

      <LegalSection title="4. Conta e senha">
        <ul className="list-disc space-y-2 pl-6">
          <li>Informe dados verdadeiros e mantenha-os atualizados.</li>
          <li>
            A senha é pessoal. Não a compartilhe: tudo o que for feito com a sua conta é considerado
            feito por você. Se suspeitar de acesso indevido, troque a senha e avise-nos.
          </li>
          <li>
            Se você der acesso a outras pessoas (por exemplo, secretária), você responde pelo uso
            que elas fizerem.
          </li>
        </ul>
      </LegalSection>

      <LegalSection title="5. O que esperamos de você">
        <ul className="list-disc space-y-2 pl-6">
          <li>
            Você é o responsável pelos dados dos seus pacientes: deve ter fundamento legal para
            registrá-los e informá-los sobre como seus dados são tratados. Veja a{' '}
            <Link
              href="/privacidade"
              className="font-semibold text-brand-700 underline-offset-2 hover:underline"
            >
              Política de Privacidade
            </Link>
            .
          </li>
          <li>
            Cumpra o Código de Ética e as normas do seu conselho profissional, inclusive sobre
            sigilo e guarda de documentos. Não use as observações do sistema para conteúdo clínico.
          </li>
          <li>
            Não use o serviço para fins ilegais, para enviar spam, para tentar acessar dados de
            outras pessoas, para testar ou burlar a segurança, nem para sobrecarregar o sistema.
          </li>
          <li>Não copie, revenda nem desmonte o sistema.</li>
        </ul>
      </LegalSection>

      <LegalSection title="6. Seus dados continuam seus">
        <p>
          Os dados que você cadastra são seus e dos seus pacientes. Nós os guardamos apenas para
          prestar o serviço. Você pode exportar os dados de um paciente e apagá-los pelo painel. O
          sistema, o nome, a marca e o código são da {LEGAL.product}.
        </p>
      </LegalSection>

      <LegalSection title="7. O que fazemos por você">
        <ul className="list-disc space-y-2 pl-6">
          <li>Manter o serviço funcionando com esforço razoável e boas práticas de segurança.</li>
          <li>Fazer cópias de segurança periódicas do banco de dados.</li>
          <li>Responder às suas dúvidas e aos pedidos sobre dados pelo e-mail {email}.</li>
        </ul>
        <p>
          Podemos fazer manutenções, que sempre que possível serão avisadas. O sistema depende de
          serviços de terceiros (hospedagem, e-mail), e falhas deles podem afetar o uso.
        </p>
      </LegalSection>

      <LegalSection title="8. Suspensão e encerramento">
        <p>
          Você pode pedir o encerramento da conta a qualquer momento. Podemos suspender ou encerrar
          o acesso, com aviso sempre que possível, se houver violação destes termos, risco à
          segurança ou ordem legal. Ao encerrar, tratamos os dados conforme a Política de
          Privacidade; antes disso, você pode exportar o que precisar.
        </p>
      </LegalSection>

      <LegalSection title="9. Limites de responsabilidade">
        <p>
          Oferecemos o serviço “como está”, sem garantia de que atenderá a todas as suas
          necessidades. Nos limites da lei, a {LEGAL.product} não responde por lucros cessantes,
          perda de agendamentos, decisões profissionais tomadas com base no sistema, nem por danos
          indiretos. Nada aqui limita responsabilidades que a lei não permita limitar, inclusive as
          previstas no Código de Defesa do Consumidor, quando aplicável.
        </p>
      </LegalSection>

      <LegalSection title="10. Mudanças e lei aplicável">
        <p>
          Podemos atualizar estes termos. A data de revisão está no topo, e mudanças importantes
          serão avisadas por e-mail. Continuar usando o serviço depois do aviso significa que você
          aceita a nova versão. Estes termos seguem a legislação brasileira.
        </p>
      </LegalSection>

      <LegalSection title="11. Contato">
        <p>Dúvidas sobre estes termos: {email}.</p>
      </LegalSection>
    </LegalPage>
  );
}
