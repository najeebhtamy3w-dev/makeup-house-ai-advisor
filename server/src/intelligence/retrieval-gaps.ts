/** Privacy-safe empty-retrieval telemetry. Never infers semantic adequacy or creates knowledge. */
import type {DB} from '../db.ts';
import {logGap} from '../cp07/growth.ts';
import {SEED_INGREDIENTS} from '../cp07/seed.ts';
import {KB} from '../science/knowledge.ts';
import {normAr} from '../advisor2/understand.ts';
import type {ConsultationPlan} from './contracts.ts';

const records=[...SEED_INGREDIENTS.map(i=>({inci:i.inci,aliases:[...i.synonyms,...i.names_ar]})),...KB.map(i=>({inci:i.inci,aliases:i.synonyms}))];
const aliases=new Map<string,string>();
const canonical=(record:{inci:string;aliases:string[]})=>[record.inci,...record.aliases].map(s=>s.toLowerCase()).find(s=>/^[a-z0-9][a-z0-9 ._-]{0,79}$/.test(s));
// Exact canonical names win over a different entry's broad synonym. All candidates come from static registries.
for(const record of records){const id=canonical(record);if(id)aliases.set(normAr(record.inci),id);}
for(const record of records){const id=canonical(record);if(id)for(const alias of record.aliases)if(!aliases.has(normAr(alias)))aliases.set(normAr(alias),id);}
const SKIN:Record<string,string>={dry:'dry skin',oily:'oily skin',combination:'combination skin',sensitive:'sensitive skin'};
const HAIR:Record<string,string>={dry:'dry hair',oily:'oily hair',colored:'colored hair',curly:'curly hair',damaged:'damaged hair'};
const CONCERNS:Record<string,string>={oil:'oiliness',dryness:'dryness',sensitivity:'sensitivity',acne:'acne',pigmentation:'hyperpigmentation',dandruff:'dandruff',hair_loss:'hair loss',breakage:'hair breakage',sun:'sun protection',hydration:'hydration',irritation:'irritation'};

/** Called only after a scientific retrieval produced zero facts. Raw question/query/memory is never read. */
export function recordEmptyScientificRetrieval(db:DB,plan:ConsultationPlan):string[]{
 const keys=new Set<string>();const add=(key:string)=>{if(keys.size<6)keys.add(key);};
 for(const value of plan.ingredients){const id=typeof value==='string'?aliases.get(normAr(value)):undefined;if(id)add('ingredient:'+id);}
 for(const [values,map]of [[plan.concerns,CONCERNS],[plan.skin,SKIN],[plan.hair,HAIR]]as const)for(const value of values){if(Object.prototype.hasOwnProperty.call(map,value))add('subject:'+map[value]);}
 if(!keys.size)add('subject:scientific_evidence');
 for(const key of keys)logGap(db,key); // Existing upsert preserves covered/dismissed state and increments a hit once per key.
 return [...keys];
}
