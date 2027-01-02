(ns clo.checks.scripts
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clo.compile :as compiler]
            [clo.spec :as spec]))

(def runtimes {:js "node" :lua "lua" :py "python3"})

(def examples
  {:lua
   "(assert (clo/infix \"==\" (clo/infix \"%\" -5 2) 1))
    (defn counter [n]
      (decl [increment | local const = 1])
      (fn [step] (set! n (clo/infix \"+\" n (clo/infix \"*\" increment step))) n))
    (assert (clo/infix \"==\" (get [7] 1) 7))
    (decl [n | local = 0])
    (repeat (set! n (clo/infix \"+\" n 1)) :until (clo/infix \">=\" n 2))
    (assert (clo/infix \"==\" n 2))
    (decl [advance | local = (counter 0)])
    (decl [obj | local = {:value 5 :read (fn [self] self.value)}])
    (assert (clo/infix \"==\" (obj:read) 5))
    (assert (clo/infix \"==\" (call obj :read) 5))
    (assert (clo/infix \"==\" (call obj .read obj) 5))
    (assert (clo/infix \"==\" (get obj :read) obj.read))
    (defn source [] obj)
    (assert (clo/infix \"==\" (clo/-> (source) (call :read)) 5))
    (decl [pair | local = (fn [] (10, 20))])
    (decl [[a b] | local = (pair)])
    (assert (clo/infix \"==\" (clo/infix \"+\" a b) 30))
    (defn forward [] (return (pair)))
    (defn swap [flip]
      (decl [[x y] | local = (1, 2)])
      (decl [[i j] | local const = (x, y)])
      (set! [x y] (j, i))
      (if flip (x, y) (return i, j)))
    (set! [a b] (forward))
    (assert (clo/infix \"and\" (clo/infix \"==\" a 10) (clo/infix \"==\" b 20)))
    (set! [a b] (swap true))
    (assert (clo/infix \"and\" (clo/infix \"==\" a 2) (clo/infix \"==\" b 1)))
    (set! [a b] (swap false))
    (assert (clo/infix \"and\" (clo/infix \"==\" a 1) (clo/infix \"==\" b 2)))
    (decl [chosen | local = (if true false (error \"eager\"))])
    (assert (clo/infix \"==\" chosen false))
    (doseq [[i value] (ipairs [1 2 3])]
      (assert (clo/infix \"==\" i value))
      (advance value))
    (print (advance 2))"

   :py
   "(assert (clo/infix \"==\" (clo/infix \"%\" -5 2) 1))
    (assert (clo/infix \"==\" (^ 5 3) 6))
    (import math :as m)
    (defn pair [x, y] (return x, y))
    (assert (clo/infix \"==\" (pair 1 2) (1, 2)))
    (defn scale [x, [by 2]]
      (set! [value factor] [x by])
      (set! value (clo/infix \"*\" value factor))
      value)
    (defn positive [items]
      (doseq [x items :when (clo/infix \">\" x 0)] (yield x)))
    (defclass Scale []
      (defn twice | classmethod [cls, x] (clo/infix \"*\" 2 x)))
    (decl [[single] = [1]])
    (decl [[[first *tail] last] = [[1 2 3] 4]])
    (import asyncio)
    (defn pages | async []
      (yield [1 2])
      (yield [3]))
    (defn items | async [row]
      (doseq [n row] (yield n)))
    (defn collect | async []
      (assert (clo/infix \"==\" (for :list [row [[1] [2]] :async n (items row)] n) [1 2]))
      (assert (clo/infix \"==\" (for :dict [:async row (pages) :when row :async n (items row)]
                   {n (clo/infix \"*\" n n)}) {1 1 2 4 3 9}))
      (defn flatten | async [rows]
        (for :list [:async row rows n row :when (clo/infix \">\" n 1)] n))
      (await (flatten (for [:async page (pages)] page))))
    (assert (clo/infix \"==\" (asyncio.run (collect)) [2 3]))
    (defn forward [f, *args, **opts] (f *args **opts))
    (decl [opts = {:by 3}])
    (decl [args = [2]])
    (assert (clo/infix \"==\" (forward scale *args **opts) 6))
    (assert (clo/infix \"==\" (forward scale #*[2] #**{:by 3}) 6))
    (assert (clo/infix \"==\" (max #*(for [x tail] (clo/infix \"*\" x 2))) 6))
    (assert (clo/infix \"==\" {#**(dict :x 1) :y 2} {:x 1 :y 2}))
    (assert (clo/infix \"==\" {**opts :by 4} {:by 4}))
    (decl [[head *rest] = [first *tail]])
    (assert (clo/infix \"==\" rest tail))
    (assert (clo/infix \"==\" (list (for [x rest] (clo/infix \"*\" x x))) [4 9]))
    (assert (clo/infix \"==\" (for :list [x rest :when (clo/infix \">\" x 1) y rest :when (clo/infix \"<\" x y)] (clo/infix \"+\" x y)) [5]))
    (assert (clo/infix \"==\" (for :set [x rest] x) (set tail)))
    (assert (clo/infix \"==\" (for :dict [[x *ys] [[1 2 3]]] {x ys}) {1 [2 3]}))
    (decl [xs = [0 1 2 3 4]])
    (decl [stop = 4])
    (assert (clo/infix \"==\" (get xs #[1:stop:2]) [1 3]))
    (assert (clo/infix \"==\" (get-in xs [#[1:] #[::-1]]) [4 3 2 1]))
    (assert (clo/infix \"==\" (get xs #[(clo/infix \"+\" 0 1) : (clo/infix \"-\" stop 1)]) [1 2]))
    (assert (clo/infix \"==\" (get xs #[:]) xs))
    (decl [lookup = {(tuple 1) 42}])
    (assert (clo/infix \"==\" (get lookup #[1,]) 42))
    (assert (clo/infix \"==\" (get lookup (1,)) 42))
    (assert (clo/infix \"==\" () (tuple)))
    (set! xs #[1:4] [7])
    (assert (clo/infix \"==\" xs [0 7 4]))
    (assert (clo/infix \"==\" (for :list [(get xs #[:]) [[1 2] [3 4]]] (sum xs)) [3 7]))
    (assert (clo/infix \"==\" xs [3 4]))
    (decl [obj = (Scale)])
    (decl [cells = [[0]]])
    (assert (clo/infix \"==\" (for :list [obj.x tail] obj.x) [2 3]))
    (assert (clo/infix \"==\" obj.x 3))
    (assert (clo/infix \"==\" (for :list [(get-in cells [0 0]) tail] (get-in cells [0 0])) [2 3]))
    (assert (clo/infix \"==\" cells [[3]]))
    (doseq [[obj.x [(get cells 0) *obj.more]] [[4 [5 6 7]]]] (assert (clo/infix \"==\" obj.x 4)))
    (assert (clo/infix \"==\" cells [5]))
    (assert (clo/infix \"==\" obj.more [6 7]))
    (assert (clo/infix \"==\" (Scale.twice first) (// last 2)))
    (assert (clo/infix \"==\" (py/list [x tail y tail :when (clo/infix \"<\" x y)] (clo/infix \"+\" x y)) [5]))
    (assert (is-not (py/bind n (^ 4 2)) None))
    (assert (clo/infix \"==\" (>> (| n 1) 1) 3))
    (decl [nums = (py/list [x (positive [-1 single 3])] (scale x :by 2))])
    (decl [[a b] = ((get nums 0), (get nums 1))])
    (try
      (raise (ValueError \"expected\"))
      (catch ValueError err (print (clo/infix \"+\" a b))))"

   :js
   "(when (clo/infix \"!==\" (clo/infix \"%\" -5 2) -1) (throw (new Error \"remainder sign\")))
    (when (clo/infix \"!==\" (^ 5 3) 6) (throw (new Error \"xor\")))
    (defn positive | export generator [items]
      (doseq [x items :when (clo/infix \">\" x 0)] (yield x)))
    (defn run | export async []
      (defn pick [{v}, ...rest] (clo/infix \"+\" v (get rest 0)))
      (decl [n | let = 0])
      (defn once [ok]
        (if ok (do (set! n (clo/infix \"+\" n 1)) :while false) (do (set! n 0) 3)))
      (when (clo/infix \"||\" (clo/infix \"!==\" (once false) 3) (clo/infix \"!=\" (once true) null) (clo/infix \"!==\" n 1))
        (throw (new Error \"post-test loop\")))
      (decl [pair | const = [2 6]])
      (decl [sparse | const = [2, , 6, ,]])
      (decl [[lo, , hi] | let = sparse])
      (when (clo/infix \"||\" (clo/infix \"!==\" sparse.length 4) (clo/infix \"!==\" (clo/infix \"+\" lo hi) 8) (sparse.hasOwnProperty 1))
        (throw (new Error \"array holes\")))
      (decl [[a b] | let = pair])
      (decl [key | const = \"x\"])
      (decl [data | const = {:x a :y b :keys [a b] :items [a b]}])
      (decl [{[key] left :items [head ...tail] ...others} | const = data])
      (decl [{:keys [first second]} | const = data])
      (decl [copy | const = {left head ...others [key] first :items [head ...tail]}])
      (when (clo/infix \"||\" (clo/infix \"!==\" copy.left 2) (clo/infix \"!==\" copy.x 2) (clo/infix \"!==\" copy.y 6)
                (clo/infix \"!==\" second 6) (clo/infix \"!==\" (get copy.items 1) 6))
        (throw (new Error \"object fields\")))
      (set! {:x b :y a} data)
      (when (clo/infix \"||\" (clo/infix \"!==\" a 6) (clo/infix \"!==\" b 2)) (throw (new Error \"assignment pattern\")))
      (set! [a b] pair)
      (doseq [{:items [x y]} [data]]
        (when (clo/infix \"!==\" (clo/infix \"+\" x y) 8) (throw (new Error \"loop pattern\"))))
      (decl [obj | var = {}])
      (when (clo/infix \"==\" obj.v null) (set! obj.v a))
      (when (clo/infix \"!==\" (pick obj b) 8) (throw (new Error \"binding\")))
      (when (clo/infix \"==\" (set! obj.v 0) null) (throw (new Error \"assignment\")))
      (decl [pixels | var = (new Uint8Array [2 6])])
      (decl [total | let = 0])
      (dotimes [i (get pixels .length)] (set! total (clo/infix \"+\" total (get pixels i))))
      (try
        (throw (new Error \"expected\"))
        (catch {message}
          (when (clo/infix \"!==\" message \"expected\") (throw (new Error \"catch pattern\")))
          (console.log (await (Promise.resolve total))))))
    (run)"})

(defn execute
  ([kind path] (execute kind path "8\n"))
  ([kind path expected]
   (let [runtime (runtimes kind)]
     (if (fs/which runtime)
       (let [result (p/shell {:shutdown p/destroy :out :string} runtime (str path))]
         (assert (= expected (:out result)) [kind (:out result)]))
       (println "Skipping native execution, missing" runtime)))))

(defn object-tests []
  (let [source "#?(:js (decl [item | let = {x y z}]) :py (decl [item = {x y}]) :lua (decl [item | local = {x y}]))"
        emit #(compiler/compile-source (compiler/dialect %1) %2)]
    (assert (= "let item = { x, y, z };\n" (emit :js source)))
    (assert (= "let item = { a: 1, b: 2, \"c\": 3, [key]: 4, value };\n"
               (emit :js "(decl [item | let = {:a 1 :b 2 \"c\" 3 [key] 4 value}])")))
    (assert (= "let a = [1, , 3];\n"
               (emit :js "#?(:js (decl [a | let = [1, , 3]]) :cs (defclass X [xs: [int,,]]))")
               (emit :js "(decl [a | let = [1,,3,]])")))
    (assert (= "let a = [, ,];\n" (emit :js "(decl [a | let = [,,]])")))
    (assert (= "item = {x: y}\n" (emit :py source)))
    (assert (= "local item = {[x] = y}\n" (emit :lua source)))
    (doseq [kind [:py :lua]]
      (assert (try (emit kind "(decl [item = {x y z}])") false
                   (catch clojure.lang.ExceptionInfo _ true))))
    (doseq [[form js] [["{x y}" "{ x, y }"]
                       ["{:x left}" "{ x: left }"]
                       ["{a b :c d}" "{ a, b, c: d }"]
                       ["[head ...tail]" "[head, ...tail]"]
                       ["[, second]" "[, second]"]
                       ["[x, , z]" "[x, , z]"]
                       ["[x, ,]" "[x, ,]"]
                       ["{x ...others}" "{ x, ...others }"]
                       ["{[key] value}" "{ [key]: value }"]
                       ["{:pos [x {y}]}" "{ pos: [x, { y }] }"]]]
      (assert (= (str "let " js " = data;\nlet copy = " js ";\n")
                 (emit :js (str "(decl [" form " | let = data]) (decl [copy | let = " form "])")))
              form))
    (doseq [code ["(decl [{x = 0} | let = data])"
                  "(defn f [] (decl [[x = 0] | const = data]))"
                  "(defn f [{:pos [(set! x 0)]}] x)"
                  "(defn f [] (set! {:x (= left 0)} data))"
                  "(doseq [{x = 0} rows] (visit x))"
                  "(try (run) (catch {message = nil} (log message)))"]]
      (assert (try (emit :js code) false
                   (catch clojure.lang.ExceptionInfo e
                     (.startsWith (ex-message e) "Destructuring defaults are unsupported")))
              code))
    (assert (= "let { [(a === b)]: x } = data;\nlet copy = { ok: (a === b), xs: [(x = 0)] };\n"
               (emit :js "(decl [{[(clo/infix \"===\" a b)] x} | let = data]) (decl [copy | let = {:ok (clo/infix \"===\" a b) :xs [(set! x 0)]}])")))
    (doseq [pattern ["{:x}" "{[] x}" "{[a b] x}" "[...]" "{...}"]]
      (assert (try (emit :js (str "(defn f [] (decl [" pattern " | const = data]))")) false
                   (catch clojure.lang.ExceptionInfo _ true))
              pattern))))

(defn javascript-access-tests [dir]
  (let [dialect (compiler/dialect :js)
        emit #(compiler/compile-source dialect %)]
    (assert (= '[(... items) (... (more))]
               (compiler/read-forms "...items (... (more))" :js)))
    (assert (= "consume(...items, ...more());\n"
               (emit "(consume ...items (... (more)))")))
    (assert (= "use(...items);\n"
               (emit "(use #?(:js ...items :py *items :c items))")))
    (assert (= "use(*items)\n"
               (compiler/compile-source (compiler/dialect :py)
                 "(use #?(:js ...items :py *items))")))
    (assert (= "use(obj?.foo, obj?.foo, obj?.foo, obj?.foo(x), obj?.foo(x), obj?.foo(x));\n"
               (emit "(use obj?.foo (get obj ?.foo) (get-in obj [?.foo])
                       (obj?.foo x) (call obj ?.foo x) (call-in obj [?.foo] x))")))
    (assert (= "use(rows?.[i], f?.(x), obj.foo?.(x), obj?.foo?.(x));\n"
               (emit "(use (get-in rows [? i]) (call f ? x)
                       (call-in obj [.foo ?] x) (call-in obj [?.foo ?] x))")))
    (assert (= "use(fetch()?.rows[i]?.foo(x).value);\n"
               (emit "(use (get (call-in (fetch) [?.rows i ?.foo] x) .value))")))
    (assert (= "obj[key?.name] = value;\n"
               (emit "(set! obj key?.name value)")))
    (doseq [bad ["(get obj ?)" "(get-in obj [])" "(get-in obj [i ?])"
                "(get-in obj [? ?.foo])" "(call-in obj [? ?])"
                "(set! obj?.foo 1)" "(set! obj ?.foo 1)" "(set! obj .foo?.bar 1)"
                "(set! (get-in obj [? i]) 1)" "(set-in! obj [?.foo] 1)"
                "(set! (get (call obj ?.foo) .bar) 1)"
                "(f (...))" "(f (... x y))"]]
      (assert (try (emit bad) false (catch clojure.lang.ExceptionInfo _ true)) bad))
    (let [file (fs/file dir "javascript-access.js")]
      (spit file
        (emit
          "(defn equal [actual, expected]
             (when (!== actual expected) (throw (new Error \"access or spread result\"))))
           (defn read [x] (+ this.value x))
           (decl [effects | let = 0,
                  absent | const = null,
                  obj | const = {:value 7 :read read}])
           (defn effect [] (++ effects))
           (defn source [] (effect) obj)
           (equal (call (source) ?.read 2) 9)
           (equal effects 1)
           (equal (call-in obj [.read ?] 3) 10)
           (equal (call-in obj [?.read ?] 4) 11)
           (equal (call-in absent [?.read ?] (effect)) undefined)
           (equal (call-in obj [?.missing ?] (effect)) undefined)
           (equal (call absent ? (effect)) undefined)
           (equal (get-in absent [? (effect) .value]) undefined)
           (equal (get (call absent ?.read (effect)) .value) undefined)
           (equal effects 1)
           (equal (get-in obj [? :value]) 7)
           (equal (get-in false [? .value]) undefined)
           (equal (get-in 0 [? .value]) undefined)
           (equal (get-in \"\" [? .length]) 0)
           (set-in! obj [.value] 8)
           (set! obj .value 9)
           (equal obj.value 9)
           (defn items [] (effect) [2 3])
           (defn fields [] (effect) {:value 4})
           (decl [xs | const = [1 (... (items))],
                  copy | const = {...obj (... (fields))},
                  rest | const = [2 3]])
           (equal xs.length 3)
           (equal (get xs 2) 3)
           (equal copy.value 4)
           (equal (Math.max ...rest (... (items))) 3)
           (equal effects 4)
           (defn ordered [] [(effect)])
           (decl [order | const = [(... (ordered)) (... (ordered))]])
           (equal (get order 0) 5)
           (equal (get order 1) 6)
           (equal effects 6)
           (defn collect [(... args)] args)
           (equal (get (collect ...rest) 1) 3)
           (console.log \"ok\")"))
      (execute :js file "ok\n"))))

(defn javascript-regex-tests [dir]
  (let [emit #(compiler/compile-source (compiler/dialect :js) %)]
    (doseq [flags ["d" "g" "i" "m" "s" "u" "v" "y" "ygimsd" "dgimsuy" "dgimsvy"
                  "gg" "uv" "G" "x"]]
      (assert (= (str "use(/a/" flags ");\n")
                 (emit (str "(use #\"(?" flags ")a\")"))) flags))
    (assert (= "use(/a/g);\n"
               (emit "(use #?(:js #\"(?g)a\" :lua #\"a\"))")))
    (assert (= "use(/(?i-m)a/);\n" (emit "(use #\"(?i-m)a\")")))
    (let [file (fs/file dir "javascript-regex.js")]
      (spit file
        (emit
          "(defn equal [actual, expected]
             (when (!== actual expected) (throw (new Error \"regex modifier result\"))))
           (equal (call \"aBa\" .replace #\"(?gi)a\" \"x\") \"xBx\")
           (equal (get-in (call #\"(?d)a\" .exec \"ba\") [.indices 0 0]) 1)
           (equal (call #\"(?m)^a\" .test \"b\\na\") true)
           (equal (call #\"(?s)a.b\" .test \"a\\nb\") true)
           (equal (call #\"(?u)^.$\" .test \"😀\") true)
           (equal (call #\"(?v)[\\p{ASCII}&&\\p{Letter}]\" .test \"A\") true)
           (equal (call #\"(?v)[\\p{ASCII}&&\\p{Letter}]\" .test \"1\") false)
           (decl [sticky | const = #\"(?y)a\"])
           (equal (call sticky .test \"ba\") false)
           (set! sticky.lastIndex 1)
           (equal (call sticky .test \"ba\") true)
           (console.log \"ok\")"))
      (execute :js file "ok\n"))))

(defn python-tests []
  (let [emit #(compiler/compile-source (compiler/dialect :py) %)
        branches "#?(:c *p :py [*p **opts])"]
    (assert (= '[(deref p)] (compiler/read-forms branches :c)))
    (assert (= '[[(py/spread p) (py/kwargs opts)]] (compiler/read-forms branches :py)))
    (assert (= "f(*obj.some_args, **obj.options)\n" (emit "(f *obj.some-args **obj.options)")))
    (assert (= "f(*items(), **options())\n" (emit "(f #*(items) #**(options))")))
    (assert (= "draw((x, y), color)\n" (emit "(draw (x, y), color)")))
    (assert (= "((x,), (f(a, b), g()), ())\n" (emit "((x,), ((f a, b), (g)), ())")))
    (assert (= "(f, x)\n" (emit "(f, x)")))
    (doseq [[index expected] [["1:4" "1:4"] [":4" ":4"] ["1:" "1:"] [":" ":"]
                              ["::" "::"] ["::-1" "::-1"] ["lo:hi:step-size" "lo:hi:step_size"]
                              [":end" ":end"] ["1:4 : 0" "1:4, :, 0"]
                              ["i," "i,"] ["1:4, :" "1:4, :"] ["i,j," "i, j,"]
                              [":, (clo/infix \"+\" i 1)" ":, (i + 1)"] [": (clo/infix \"+\" i 1)" ":(i + 1)"]
                              ["(clo/infix \"+\" i 1) :, : (clo/infix \"+\" j 1)" "(i + 1):, :(j + 1)"]
                              ["(f a, b), :" "f(a, b), :"] ["(get ys #[i,]), j" "ys[i,], j"]
                              ["\"a:b\"" "\"a:b\""] [": (len xs)" ":len(xs)"]]]
      (assert (= (str "xs[" expected "]\n") (emit (str "(get xs #[" index "])"))) index))
    (assert (= "xs[\"end\"]\n" (emit "(get xs :end)")))
    (assert (= "xs[1:4]\n" (emit "(py/slice xs 1 4)")))
    (assert (= "xs[:4]\n" (emit "(py/slice xs nil 4)") (emit "(py/slice xs None 4)")))
    (assert (= "(*row for row in rows)\n" (emit "(for [row rows] *row)")))
    (assert (= "{*row for row in rows}\n" (emit "(for :set [row rows] *row)")))
    (assert (= "(f() * x)\n" (emit "(clo/infix \"*\"(f) x)")))
    (doseq [code ["(f #&(x))" "(f (py/spread xs))" "(f (py/kwargs opts))" "#*"
                  "(get x #[])" "(get x #[1:2:3:4])" "(get x #[:::])" "(decl [x = #[1:2]])"
                  "(get x #[,])" "(get x #[,i])" "(get x #[i,,j])"
                  "(,)" "(,x)" "(x,, y)"
                  "(for :dict [x xs] x x)" "(for :dict [x xs] {})"
                  "(for :dict [x xs] {x 1 y 2})" "(for :dict [x xs] {**x})"
                  "(for :dict [x xs] *x)" "(for :list [x xs] **x)"
                  "(for :async [x xs] x)" "(for [:async] x)" "(for [:async x] x)"
                  "(for [x xs :async] x)" "(for [:async :when x] x)"
                  "(for [:async :async x xs] x)" "(for :other [x xs] x)" "(for [:when x] x)"
                  "(for [(clo/infix \"+\" x 1) xs] x)" "(for [[x (f)] xs] x)" "(doseq [42 xs] (f))"
                  "(decl [[*a *b] = xs])" "(decl [[**opts] = xs])" "(decl [x = {**opts :key}])"]]
      (assert (try (emit code) false (catch clojure.lang.ExceptionInfo _ true)) code))))

(defn result-tests []
  (let [lua #(compiler/compile-source (compiler/dialect :lua) %)
        py #(compiler/compile-source (compiler/dialect :py) %)
        source "#?(:lua (defn pair [] (x, y)) :py (defn pair [] (x, y)))"]
    (assert (= "local function pair()\n  return x, y\nend\n" (lua source)))
    (assert (= "def pair():\n  return (x, y)\n" (py source)))
    (assert (= "local a, b = nil, nil\n" (lua "(decl [[a b] | local = (nil, nil)])")))
    (assert (= "return f(x, y), g(), z\n" (lua "(return (f x, y), (g), z)")))
    (assert (= "return x, y\n" (py "(return x, y)")))
    (assert (= "return (x, y)\n" (py "(return (x, y))")))
    (assert (= "return (x,)\n" (py "(return x,)")))
    (doseq [emit [lua py]
            code ["(return x y)" "(return x,, y)" "(return x, y z)"]]
      (assert (try (emit code) false (catch clojure.lang.ExceptionInfo _ true)) code))
    (doseq [code ["(lua/values a b)" "(f (x, y))" "(decl [a = (x, y)])" "(return x,)"
                  "(defn bad [] (x,))" "(defn bad [] (a, b) 1)"]]
      (assert (try (lua code) false (catch clojure.lang.ExceptionInfo _ true)) code))))

(defn infix-tests [dir]
  (let [dest (fs/create-dirs (fs/path dir "infix"))
        source (fs/file dest "infix.clo")]
    (spit source
      "#clo {:langs [:js :lua :py]
             :subs {false [false false False]
                    true [true true True]
                    FIRST [0 1 0]
                    (= a b) [(clo/infix \"===\" a b) (clo/infix \"==\" a b) (clo/infix \"==\" a b)]
                    (and a b ...) [(clo/infix \"&&\" a b ...)
                                   (clo/infix \"and\" a b ...)
                                   (clo/infix \"and\" a b ...)]
                    (- a) [(clo/prefix \"-\" a) (clo/prefix \"-\" a) (clo/prefix \"-\" a)]
                    (- a b ...) [(clo/infix \"-\" a b ...) (clo/infix \"-\" a b ...) (clo/infix \"-\" a b ...)]
                    (verify x) [(verify x) (assert x) (assert x)]}}
       #?(:js (defn verify [value]
                (when (clo/prefix \"!\" value) (throw (new Error \"infix check failed\")))))
       (decl [calls | #?(:js let :lua local) = [0]])
       (defn nextValue []
         (set! calls FIRST (clo/infix \"+\" (get calls FIRST) 1))
         (get calls FIRST))
       (verify (= (and false (nextValue)) false))
       (verify (= (get calls FIRST) 0))
       (verify (= (- (nextValue) (nextValue)) -1))
       (verify (= (get calls FIRST) 2))
       (verify (= (clo/-> true (and (nextValue) (nextValue))) 4))
       (verify (= (get calls FIRST) 4))
       (verify (= (- (nextValue)) -5))
       (verify (= (get calls FIRST) 5))")
    (compiler/compile! source dest #{})
    (doseq [kind (keys runtimes)]
      (execute kind (fs/path dest (str "infix." (name kind))) ""))))

(defn exponent-tests [dir]
  (let [dest (fs/create-dirs (fs/path dir "exponents"))]
    (doseq [kind (keys runtimes)
            :let [head (if (= :lua kind) "^" "**")
                  equal (if (= :js kind) "===" "==")
                  first-index (if (= :lua kind) 1 0)
                  power #(str "(" head " " % ")")
                  verify (fn [value expected]
                           (str "(verify (clo/infix " (pr-str equal) " " value " " expected "))\n"))
                  source (fs/file dest (str "power." (name kind) ".clo"))]]
      (spit source
        (str "#clo {:langs [" kind "]}\n"
             (if (= :js kind)
               "(defn verify [value] (when (clo/prefix \"!\" value) (throw (new Error \"exponent check failed\"))))\n"
               "(defn verify [value] (assert value) (return))\n")
             (verify (power "2 3") 8)
             (verify (power "2 3 2") 512)
             (verify (power (str (power "2 3") " 2")) 64)
             (verify (power "-2 2") 4)
             (verify (power "2 -3") 0.125)
             (verify "#?(:js (^ 5 3) :py (^ 5 3) :lua (^ 5 3))"
                     "#?(:js 6 :py 6 :lua 125)")
             (verify (str "(clo/-> 2 (" head " 3))") 8)
             "(decl [calls" (case kind :js " | const" :lua " | local" "") " = [0]])\n"
             "(defn nextValue []\n"
             "  (set! calls " first-index " (clo/infix \"+\" (get calls " first-index ") 1))\n"
             "  (get calls " first-index "))\n"
             (verify (power "(nextValue) (nextValue)") 1)
             (verify (str "(get calls " first-index ")") 2)))
      (compiler/compile! source dest #{})
      (execute kind (fs/path dest (str "power." (name kind))) ""))))

(defn comparison-chain-tests [dir]
  (let [dest (fs/create-dirs (fs/path dir "comparison-chains"))
        source (fs/file dest "chains.py.clo")]
    (spit source
      "#clo {:langs [:py]}
       (assert (< 1 2 3))
       (assert (<= 1 1 2))
       (assert (> 3 2 1))
       (assert (>= 3 3 2))
       (decl [calls | #?(:lua local) = [0]])
       (defn nextValue []
         (set! calls 0 (clo/infix \"+\" (get calls 0) 1))
         (get calls 0))
       (assert (< (nextValue) (nextValue) (nextValue)))
       (assert (clo/infix \"==\" (get calls 0) 3))
       (assert (clo/prefix \"not\" (< 3 2 (nextValue))))
       (assert (clo/infix \"==\" (get calls 0) 3))
       (assert (clo/-> 0 (< 1 2)))")
    (compiler/compile! source dest #{})
    (execute :py (fs/path dest "chains.py") "")))

(defn check! [dir]
  (javascript-access-tests dir)
  (javascript-regex-tests dir)
  (exponent-tests dir)
  (comparison-chain-tests dir)
  (infix-tests dir)
  (result-tests)
  (python-tests)
  (object-tests)
  (doseq [kind [:js :py :lua]
          head '[inc dec pos? zero? count]]
    (assert (not (get-in (compiler/dialect kind) [:expressions head])) [kind head]))
  (let [module (compiler/read-module
                 "#clo {:langs [:js :lua]
                        :subs {(= a b) [(clo/infix \"===\" a b) (clo/infix \"==\" a b)]
                               (count xs) [(get xs .length) (lua/len xs)]}}
                  #?(:js (decl [n | let = (count (items))])
                     :lua (decl [n | local = (count (items))]))
                  (use (= n 0))
                  (use (clo/-> (items) count))
                  (use (clo/-> (items) (count)))")
        outputs (compiler/compile-module module "audit.clo" {})]
    (assert (= ["let n = items().length;\nuse((n === 0));\nuse(items().length);\nuse(items().length);\n"
                "local n = (#items())\nuse((n == 0))\nuse((#items()))\nuse((#items()))\n"]
               (mapv :code outputs))))
  (let [source "#?(:js (use (clo/infix \"===\" (left) (right)) (clo/infix \"!==\" x null))
                   :lua (use (lua/len (items))))"
        emit #(compiler/compile-source (compiler/dialect %1) %2)]
    (assert (= "use((left() === right()), (x !== null));\n" (emit :js source)))
    (assert (= "use((#items()))\n" (emit :lua source))))
  (let [source "#?(:js (use (clo/infix \"==\" x null) (clo/infix \"!=\" x null) (clo/infix \"===\" x null) (clo/infix \"!==\" x null))
                   :py (use (is x None) (is-not x None))
                   :lua (use (clo/infix \"==\" x nil) (clo/infix \"~=\" x nil)))"
        emit #(compiler/compile-source (compiler/dialect %1) %2)]
    (assert (= "use((x == null), (x != null), (x === null), (x !== null));\n" (emit :js source)))
    (assert (= "use((x is None), (x is not None))\n" (emit :py source)))
    (assert (= "use((x == nil), (x ~= nil))\n" (emit :lua source))))
  (let [dest (fs/create-dirs (fs/path dir "scripts"))
        source (fs/file spec/root "test/scripts.clo")]
    (spit (fs/file dest "package.json") "{\"type\":\"module\"}")
    (compiler/compile! source dest #{})
    (compiler/compile! source dest #{"--check"})
    (doseq [[kind code] examples]
      (let [suffix (str "." (name kind))
            file (fs/file dest (str "example" suffix))]
        (execute kind (fs/path dest (str "scripts" suffix)))
        (spit file (compiler/compile-source (compiler/dialect kind) code))
        (execute kind file)))
    (doseq [source ["#\"open" "#\"a\nb\"" "#\"*x\""]]
      (assert (try (compiler/read-forms source :js) false
                   (catch clojure.lang.ExceptionInfo _ true)) source))
    (doseq [pattern ["a|b" "(?m)^a" "(ab)" "a{2}" "\\b" "\\1" "a*?" "?x"
                     "x^" "$x" "[z-a]" "[a" "[]" "[\\s]" "é+"]]
      (assert (try (compiler/read-forms (str "#\"" pattern "\"") :lua) false
                   (catch clojure.lang.ExceptionInfo _ true)) pattern))
    (doseq [kind (keys runtimes)
            bad (cond-> ["(var n 1)"
                         "(defn foo [x] (let [a x] (visit a) a))" "(defn foo [] (doseq [x] (run)))"
                         "(defn foo [] (dotimes [i: int 3] (run)))" "(defn bad [] (set! 3 4))"
                         "(defn bad [] (get-in x [->field]))"
                         (case kind
                           :lua "(defn bad [] (await (run)))"
                           :js "(defn bad [] (py/slice a 0 1))"
                           :py "(defn bad [] (lua/call x .read))")]
                  (not= kind :js) (conj "(defn bad [] (var n 1) n)")
                  (= kind :js) (conj "(== x)" "(!= x y z)")
                  (= kind :py) (conj "(f #\"abc\")"))]
      (assert (try (compiler/compile-source (compiler/dialect kind) bad) false
                   (catch clojure.lang.ExceptionInfo _ true))
              [kind bad]))))
