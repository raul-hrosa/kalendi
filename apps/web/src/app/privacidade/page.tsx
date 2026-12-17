import type { Metadata } from 'next';
import { LegalPage, LegalSection } from '@/components/legal/legal-page';
import { LEGAL } from '@/lib/legal';

export const metadata: Metadata = {
  title: `Política de Privacidade | ${LEGAL.product}`,
  description: `Como a ${LEGAL.product} trata os dados de psicólogas e de pacientes, conforme a LGPD.`,
};

const email = (
  <a
    href={`mailto:${LEGAL.contactEmail}`}
    className="font-semibold text-brand-700 underline-offset-2 hover:underline"
  >
    {LEGAL.contactEmail}
  </a>
);

/** Texto da política: descreve o que o sistema de fato guarda. Mudou o produto, revise aqui. */
export default function PrivacyPage() {
  return (
    <LegalPage
      title="Política de Privacidade"
      intro={`A ${LEGAL.product} é uma agenda online para psicólogas e psicólogos que atendem sozinhos. Esta página explica, em linguagem simples, quais dados tratamos, para quê, com quem os compartilhamos e como você pode exercer os seus direitos, conforme a Lei Geral de Proteção de Dados (LGPD, Lei nº 13.709/2018).`}
    >
      <LegalSection title="1. Em resumo">
        <ul className="list-disc space-y-1 pl-6">
          <li>Guardamos só o necessário para a agenda funcionar.</li>
          <li>Não vendemos dados e não os usamos para publicidade.</li>
          <li>
            A psicóloga é quem decide sobre os dados dos seus pacientes. A {LEGAL.product} os guarda
            e protege em nome dela.
          </li>
          <li>
            O sistema não é prontuário. Recomendamos não registrar conteúdo clínico no campo de
            observações.
          </li>
          <li>Você pode pedir acesso, correção ou exclusão dos seus dados quando quiser.</li>
        </ul>
      </LegalSection>

      <LegalSection title="2. Quem trata os seus dados">
        <p>Existem duas situações, e o papel da {LEGAL.product} muda em cada uma:</p>
        <ul className="list-disc space-y-2 pl-6">
          <li>
            <strong>Dados da conta da psicóloga</strong> (nome, e-mail, senha, endereço da agenda):
            a {LEGAL.product} é a <strong>controladora</strong>, ou seja, decide como e para quê
            esses dados são usados.
          </li>
          <li>
            <strong>Dados dos pacientes</strong> (cadastro, sessões, pagamentos): a psicóloga é a{' '}
            <strong>controladora</strong>, porque é ela quem atende e decide o que registrar. A{' '}
            {LEGAL.product} atua como <strong>operadora</strong>: guarda e processa esses dados
            apenas para prestar o serviço, seguindo as instruções da psicóloga.
          </li>
        </ul>
        <p>
          Se você é paciente e quer saber o que a sua psicóloga registrou, ou pedir correção ou
          exclusão, fale primeiro com ela. Se preferir, escreva para {email} e encaminhamos o seu
          pedido.
        </p>
      </LegalSection>

      <LegalSection title="3. Quais dados tratamos">
        <p>
          <strong>Da psicóloga:</strong> nome, e-mail, senha (guardada apenas de forma irreversível,
          nunca em texto legível), nome do consultório, endereço da página de agendamento, fuso
          horário, horários de atendimento, serviços e valores que ela cadastra.
        </p>
        <p>
          <strong>Dos pacientes:</strong> nome, telefone e e-mail, informados pela psicóloga ou pelo
          próprio paciente ao pedir um horário; datas, horários e modalidade (presencial ou online)
          das sessões; valor e situação do pagamento; link da sessão online; e o texto livre que a
          psicóloga escrever nas observações.
        </p>
        <p>
          <strong>Dados técnicos:</strong> endereço IP, data e hora de acesso e ações importantes
          (como entrar na conta, trocar a senha ou exportar dados), registrados para segurança, para
          limitar tentativas abusivas e para investigar problemas.
        </p>
        <p>
          <strong>Mensagens do sistema:</strong> enviamos e-mails de confirmação de conta, convite,
          redefinição de senha e avisos de sessão. Os avisos de sessão enviados a pacientes são
          neutros de propósito: não trazem o nome do profissional nem o motivo do atendimento.
        </p>
      </LegalSection>

      <LegalSection title="4. Para que usamos e em que base legal">
        <ul className="list-disc space-y-2 pl-6">
          <li>
            <strong>Prestar o serviço contratado</strong> (agenda, pacientes, financeiro,
            agendamento público, área do paciente): execução de contrato.
          </li>
          <li>
            <strong>Manter o sistema seguro</strong> (registros de acesso, limite de tentativas,
            prevenção de fraude): legítimo interesse e cumprimento de obrigações legais, como a
            guarda de registros de acesso prevista no Marco Civil da Internet.
          </li>
          <li>
            <strong>Falar com você</strong> sobre a conta, o convite e o suporte: execução de
            contrato.
          </li>
          <li>
            <strong>Melhorar o produto</strong> durante a fase de parceiros, usando o que as
            psicólogas nos dizem de forma voluntária: legítimo interesse. Não usamos o conteúdo dos
            atendimentos para isso.
          </li>
        </ul>
        <p>
          Dados de saúde são dados pessoais sensíveis. O tratamento dos dados dos pacientes é
          conduzido pela psicóloga, dentro da sua atividade profissional e do sigilo que a profissão
          exige.
        </p>
      </LegalSection>

      <LegalSection title="5. Com quem compartilhamos">
        <p>
          Usamos prestadores de serviço (operadores) que tratam dados apenas para nos atender, sob
          contrato:
        </p>
        <ul className="list-disc space-y-1 pl-6">
          <li>
            <strong>DigitalOcean:</strong> servidores onde ficam a aplicação e o banco de dados.
          </li>
          <li>
            <strong>Vercel:</strong> hospedagem das telas do site e do painel.
          </li>
          <li>
            <strong>Resend:</strong> envio dos e-mails do sistema.
          </li>
          <li>
            <strong>Asaas:</strong> cobrança da assinatura, quando ela existir. Hoje não há cobrança
            durante o piloto.
          </li>
        </ul>
        <p>
          Esses prestadores podem processar dados em servidores fora do Brasil. Nesses casos, a
          transferência acontece para executar o serviço, com as salvaguardas da LGPD. Também
          podemos compartilhar dados por ordem judicial ou para cumprir obrigação legal. Não
          vendemos nem alugamos dados pessoais.
        </p>
      </LegalSection>

      <LegalSection title="6. Cookies">
        <p>Usamos apenas cookies essenciais, sem rastreamento nem publicidade:</p>
        <ul className="list-disc space-y-1 pl-6">
          <li>
            <strong>rhrosa_session:</strong> mantém a psicóloga conectada por até 12 horas. Não pode
            ser lido por scripts da página.
          </li>
          <li>
            <strong>psy_patient:</strong> mantém o paciente conectado à sua área, por até 30 dias,
            depois de abrir o link de acesso recebido por e-mail.
          </li>
        </ul>
        <p>Não usamos ferramentas de análise de audiência nem pixels de anúncios no aplicativo.</p>
      </LegalSection>

      <LegalSection title="7. Como protegemos">
        <ul className="list-disc space-y-1 pl-6">
          <li>Conexão criptografada (HTTPS) em todas as telas.</li>
          <li>Senhas guardadas com algoritmo de hash forte, e nunca em texto legível.</li>
          <li>Cada psicóloga acessa somente os dados da própria agenda.</li>
          <li>Limite de tentativas de login e de pedidos, para frear abusos.</li>
          <li>
            Registro das ações importantes. O acesso da nossa equipe ao painel de uma psicóloga
            exige um motivo, é temporário e fica registrado.
          </li>
          <li>Cópias de segurança periódicas do banco de dados.</li>
        </ul>
        <p>
          Nenhum sistema é totalmente imune a falhas. Se houver um incidente que possa causar risco
          ou dano relevante, avisaremos as pessoas afetadas e a Autoridade Nacional de Proteção de
          Dados (ANPD), como a lei exige.
        </p>
      </LegalSection>

      <LegalSection title="8. Por quanto tempo guardamos">
        <p>
          Guardamos os dados enquanto a conta existir. A psicóloga pode exportar os dados de um
          paciente e também apagá-los: ao apagar, o cadastro é anonimizado e as sessões futuras são
          canceladas, e o histórico financeiro é mantido sem identificação do paciente. Ao encerrar
          a conta, excluímos ou anonimizamos os dados em prazo razoável, salvo quando a lei exigir a
          guarda (por exemplo, registros de acesso). Cópias de segurança expiram de forma automática
          pouco tempo depois.
        </p>
        <p>
          Atenção: a psicóloga tem deveres próprios de guarda de documentos profissionais. O sistema
          não substitui o prontuário nem o cumprimento desses deveres.
        </p>
      </LegalSection>

      <LegalSection title="9. Seus direitos">
        <p>Você pode pedir, a qualquer momento e sem custo:</p>
        <ul className="list-disc space-y-1 pl-6">
          <li>confirmação de que tratamos dados seus e acesso a eles;</li>
          <li>correção de dados incompletos, errados ou desatualizados;</li>
          <li>
            anonimização, bloqueio ou eliminação de dados desnecessários ou tratados em excesso;
          </li>
          <li>portabilidade dos dados;</li>
          <li>informação sobre com quem compartilhamos os seus dados;</li>
          <li>revogação de consentimento, quando o tratamento depender dele.</li>
        </ul>
        <p>
          Escreva para {email}. Respondemos em prazo razoável e podemos pedir informações para
          confirmar quem você é, porque não entregamos dados a quem não possa provar que são seus.
          Você também pode reclamar à ANPD.
        </p>
      </LegalSection>

      <LegalSection title="10. Crianças e adolescentes">
        <p>
          O cadastro na {LEGAL.product} é para profissionais adultos. Quando a psicóloga atende
          crianças ou adolescentes, ela é responsável por registrar os dados com a autorização de um
          responsável legal, como a lei e a ética profissional exigem.
        </p>
      </LegalSection>

      <LegalSection title="11. Mudanças nesta política">
        <p>
          Podemos atualizar este texto. A data de revisão está no topo da página. Mudanças
          importantes serão avisadas por e-mail às psicólogas com conta.
        </p>
      </LegalSection>

      <LegalSection title="12. Fale com a gente">
        <p>Dúvidas, pedidos sobre dados pessoais ou denúncias de uso indevido: {email}.</p>
      </LegalSection>
    </LegalPage>
  );
}
