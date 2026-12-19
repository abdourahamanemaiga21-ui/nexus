# Notice — composants adaptés d'Everything Claude Code (ECC)

Nexus intègre des **démarches** issues du projet
[Everything Claude Code](https://github.com/affaan-m/ECC) (auteur : Affaan
Mustafa), distribué sous licence MIT.

Les textes ont été **réécrits, condensés et traduits** pour tenir dans un
prompt mobile (≤ 900 caractères par compétence) et pour respecter les
contraintes d'Android : pas de shell, pas de système de fichiers du projet, pas
de MCP, pas de hooks. Aucun fichier d'ECC n'est copié tel quel, aucun de ses
scripts n'est exécuté.

## Licence du projet source

```
MIT License

Copyright (c) 2026 Affaan Mustafa

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Correspondance compétence Nexus → source ECC

| Compétence (`core/skill`) | Sources adaptées |
|---|---|
| `analyse-avant-action` | `skills/change-impact` |
| `verification` | `skills/verification-loop` (MIT) |
| `securite` | `skills/security-review`, `skills/safety-guard` |
| `tdd` | `skills/tdd-workflow`, `rules/kotlin/testing` |
| `auto-evaluation` | `skills/agent-self-evaluation` |
| `kotlin-android` | `skills/kotlin-patterns`, `skills/kotlin-coroutines-flows`, `rules/kotlin/*` |
| `android-architecture` | `skills/android-clean-architecture` |
| `erreurs-silencieuses` | `agents/silent-failure-hunter`, `skills/error-handling` |
| `recherche-doc` | `agents/docs-lookup` (MCP retiré), `skills/codebase-onboarding` |
| `planification` | `agents/planner`, `skills/plan-orchestrate`, `skills/blueprint` |

## Rôles Nexus → agents ECC de référence

| Rôle | Agents ECC de référence |
|---|---|
| `DEVELOPER` | `code-architect`, `code-explorer`, `code-simplifier` |
| `DEBUGGER` | `build-error-resolver`, `kotlin-build-resolver`, `silent-failure-hunter` |
| `PLANNER` | `planner`, `architect` |
| `TESTER` | `tdd-guide`, `pr-test-analyzer` |
| `REVIEWER` | `code-reviewer`, `kotlin-reviewer`, `security-reviewer` |
| `RESEARCHER` | `code-explorer`, `docs-lookup` |

## Ce qui n'est PAS repris d'ECC

- `commands/` (slash-commands Claude Code, `$ARGUMENTS`, Task tool) ;
- `hooks/` (scripts `node -e`, `CLAUDE_PLUGIN_ROOT`) ;
- `mcp-configs/`, `.mcp.json` (serveurs MCP, dont Context7) ;
- `scripts/`, `ecc2/`, `docker/`, `plugins/`, `workflows/*.js` ;
- les skills sous Apache-2.0 ou CC-BY-SA-4.0 (hors périmètre) ;
- les agents exigeant l'écriture de fichiers, `git`, Playwright ou un
  exécuteur de tests sur l'appareil : Nexus n'a ni shell ni espace de travail.

Les rôles Nexus ne reçoivent **aucun outil** : `AIRequest` n'a pas de champ
outil et `SpecialistRunner.run()` n'en transmet aucun. La valeur `read_screen`
portée par `ToolGrant` dans les fiches est une **déclaration d'intention**, pas
un filtre appliqué : `ToolGrant.filter()` n'est appelé nulle part en production
(les tests de garde le couvrent). Les appels, SMS, réglages et suppressions
restent dans l'agent device de Nexus, derrière `SecurityPolicy` et la
confirmation de l'utilisateur.
