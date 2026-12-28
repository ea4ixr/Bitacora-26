// Barra de título y marco propios de Bitácora 26 para todas las ventanas (oscura, esquinas redondeadas, botones – □ ✕).
import javax.swing.*;import java.awt.*;import java.awt.event.*;
/** Barra de título propia: oscura, con – □ ✕ (la ✕ roja al pasar). Sustituye el dibujo de la barra de Java. */
public class VentanasB26 {
  static final int RADIO=22;
  static final Color FONDO=new Color(27,38,56), TEXTO=new Color(232,238,248), HOVER=new Color(52,68,96), ROJO=new Color(200,50,50), BORDE=new Color(143,166,200);
  static void instalar(){
    JFrame.setDefaultLookAndFeelDecorated(true); JDialog.setDefaultLookAndFeelDecorated(true);
    UIManager.put("RootPane.frameBorder", new javax.swing.plaf.BorderUIResource(BorderFactory.createLineBorder(BORDE,2)));
    for(String k:new String[]{"RootPane.plainDialogBorder","RootPane.informationDialogBorder","RootPane.errorDialogBorder","RootPane.questionDialogBorder","RootPane.warningDialogBorder","RootPane.colorChooserDialogBorder","RootPane.fileChooserDialogBorder"})
      UIManager.put(k,new javax.swing.plaf.BorderUIResource(BorderFactory.createLineBorder(BORDE,2)));
    Toolkit.getDefaultToolkit().addAWTEventListener(ev->{ if(ev.getID()==WindowEvent.WINDOW_OPENED && ev.getSource() instanceof RootPaneContainer rc && ev.getSource() instanceof Window w) poner(w, rc.getRootPane()); }, AWTEvent.WINDOW_EVENT_MASK);
  }
  /** Botones de la barra como los del programa: pastillas claras con esquinas redondeadas. */
  static JButton boton(String t, boolean cerrar){
    JButton b=new JButton(t){
      boolean encima;
      { addMouseListener(new MouseAdapter(){public void mouseEntered(MouseEvent e){encima=true;repaint();} public void mouseExited(MouseEvent e){encima=false;repaint();}}); }
      protected void paintComponent(Graphics g0){
        Graphics2D g=(Graphics2D)g0.create(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(encima&&cerrar?ROJO:encima?new Color(255,255,255):new Color(230,233,239));
        g.fillRoundRect(2,4,getWidth()-4,getHeight()-8,10,10);
        g.setColor(encima&&cerrar?Color.WHITE:new Color(27,38,56)); g.setFont(new Font("Dialog",Font.BOLD,12));
        FontMetrics fm=g.getFontMetrics(); String s=getText();
        g.drawString(s,(getWidth()-fm.stringWidth(s))/2,(getHeight()+fm.getAscent()-fm.getDescent())/2); g.dispose(); } };
    b.setFocusable(false); b.setBorderPainted(false); b.setContentAreaFilled(false); b.setOpaque(false);
    b.setPreferredSize(new Dimension(34,30)); b.setToolTipText(t.equals("✕")?"Cerrar":t.equals("–")?"Minimizar":"Maximizar");
    return b;
  }
  static void poner(Window w, JRootPane rp){
    JComponent tp=null;
    for(Component c: rp.getLayeredPane().getComponents()) if(c.getClass().getName().contains("TitlePane")) tp=(JComponent)c;
    if(tp==null || tp.getClientProperty("b26")!=null) return;
    tp.putClientProperty("b26",1);
    tp.removeAll(); tp.setLayout(new BorderLayout());
    JPanel barra=new JPanel(new BorderLayout()); barra.setBackground(FONDO); barra.setBorder(BorderFactory.createMatteBorder(0,0,1,0,new Color(62,80,108)));
    JLabel tit=new JLabel(titulo(w)); tit.setForeground(TEXTO); tit.setFont(new Font("Dialog",Font.PLAIN,13)); tit.setBorder(BorderFactory.createEmptyBorder(0,12,0,10));
    if(w instanceof Frame f && f.getIconImage()!=null) tit.setIcon(new ImageIcon(f.getIconImage().getScaledInstance(16,16,Image.SCALE_SMOOTH)));
    tit.setIconTextGap(8);
    barra.add(tit,BorderLayout.CENTER);
    JPanel bs=new JPanel(new FlowLayout(FlowLayout.RIGHT,3,0)); bs.setBorder(BorderFactory.createEmptyBorder(0,0,0,6)); bs.setOpaque(false);
    if(w instanceof Frame f){
      // Al maximizar, sin tapar la barra de tareas de Windows
      f.setMaximizedBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
      if((f.getExtendedState()&Frame.MAXIMIZED_BOTH)!=0){ f.setExtendedState(Frame.NORMAL); f.setExtendedState(Frame.MAXIMIZED_BOTH); }
      JButton min=boton("–",false), max=boton("□",false);
      min.addActionListener(e->f.setExtendedState(f.getExtendedState()|Frame.ICONIFIED));
      max.addActionListener(e->f.setExtendedState((f.getExtendedState()&Frame.MAXIMIZED_BOTH)!=0?Frame.NORMAL:Frame.MAXIMIZED_BOTH));
      if(f.isResizable()){ bs.add(min); bs.add(max);} else bs.add(min);
    }
    // 2.60: los diálogos que lo piden (Ajustes de DIGITALES) también se pueden poner a toda la pantalla y volver
    Runnable grande = null;
    if(w instanceof JDialog dg && dg.isResizable() && Boolean.TRUE.equals(rp.getClientProperty("b26.maximizar"))){
      Rectangle[] antes={null};
      grande=()->{ Rectangle p=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if(p.equals(dg.getBounds())){ if(antes[0]!=null) dg.setBounds(antes[0]); else { dg.setSize(p.width*3/4,p.height*3/4); dg.setLocationRelativeTo(null); } }
        else { antes[0]=dg.getBounds(); dg.setBounds(p); } dg.validate(); };
      JButton max=boton("□",false); Runnable gr=grande; max.addActionListener(e->gr.run()); bs.add(max);
    }
    final Runnable aLoGrande=grande;
    JButton x=boton("✕",true); x.addActionListener(e->w.dispatchEvent(new WindowEvent(w,WindowEvent.WINDOW_CLOSING)));
    bs.add(x); barra.add(bs,BorderLayout.EAST);
    // Mover la ventana arrastrando la barra (botón izquierdo); doble clic: maximizar
    MouseAdapter mover=new MouseAdapter(){ Point p0; Point w0;
      public void mousePressed(MouseEvent e){ if(SwingUtilities.isLeftMouseButton(e)){ p0=e.getLocationOnScreen(); w0=w.getLocation(); } }
      public void mouseDragged(MouseEvent e){ if(p0==null) return; if(w instanceof Frame f && (f.getExtendedState()&Frame.MAXIMIZED_BOTH)!=0) return;
        Point p=e.getLocationOnScreen(); w.setLocation(w0.x+p.x-p0.x, w0.y+p.y-p0.y); }
      public void mouseReleased(MouseEvent e){ p0=null; }
      public void mouseClicked(MouseEvent e){ if(aLoGrande!=null){ if(e.getClickCount()==2 && SwingUtilities.isLeftMouseButton(e)) aLoGrande.run(); return; } if(e.getClickCount()==2 && SwingUtilities.isLeftMouseButton(e) && w instanceof Frame f && f.isResizable())
        f.setExtendedState((f.getExtendedState()&Frame.MAXIMIZED_BOTH)!=0?Frame.NORMAL:Frame.MAXIMIZED_BOTH); } };
    for(JComponent c:new JComponent[]{barra,tit}){ c.addMouseListener(mover); c.addMouseMotionListener(mover); }
    tp.add(barra,BorderLayout.CENTER);
    w.addPropertyChangeListener("title", e->tit.setText(titulo(w)));
    // Esquinas redondeadas y suaves (como en el boceto): la ventana es transparente fuera de la curva
    // y el marco se dibuja encima de todo con suavizado. Maximizada: recta.
    rp.setOpaque(false);
    rp.setBorder(new javax.swing.border.AbstractBorder(){   // franja casi invisible: sirve para agarrar y estirar la ventana
      public void paintBorder(Component c, Graphics g, int x, int y, int wi, int he){ g.setColor(new Color(0,0,0,2)); g.fillRect(x,y,wi,3); g.fillRect(x,he-3,wi,3); g.fillRect(x,y,3,he); g.fillRect(wi-3,y,3,he); }
      public Insets getBorderInsets(Component c){ return new Insets(3,3,3,3); } });
    // La ventana principal NO es transparente: con la cascada y el CAT se repinta muchas veces por segundo y una ventana
    // transparente obliga a Windows a recomponerla entera cada vez (eso hacía ir la cascada a trompicones).
    final boolean principal = w instanceof LibroGuardiaUI;
    if (!principal) { try { w.setBackground(new Color(0,0,0,0)); } catch (Exception ignored) { } }
    // Al hacer la ventana transparente Java deja el contenido sin fondo: se le devuelve
    if (rp.getContentPane() instanceof JComponent cp) { cp.setOpaque(true); if (cp.getBackground() == null || cp.getBackground().getAlpha() < 255) cp.setBackground(FONDO); }
    JComponent marco=new JComponent(){
      @Override public boolean contains(int x,int y){ return false; }   // no tapa los clics
      @Override protected void paintComponent(Graphics g0){
        boolean max=principal || (w instanceof Frame f && (f.getExtendedState()&Frame.MAXIMIZED_BOTH)!=0);
        // Si lo que se repinta está lejos de los bordes (la cascada, la pantalla de frecuencias...), no hay nada que dibujar
        Rectangle cl=g0.getClipBounds(); int m=RADIO+4;
        if(cl!=null && cl.x>m && cl.y>m && cl.x+cl.width<getWidth()-m && cl.y+cl.height<getHeight()-m) return;
        Graphics2D g=(Graphics2D)g0.create(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
        int wi=getWidth(), he=getHeight();
        if(!max){
          java.awt.geom.Area fuera=new java.awt.geom.Area(new Rectangle(0,0,wi,he));
          fuera.subtract(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(0,0,wi,he,RADIO,RADIO)));
          g.setComposite(AlphaComposite.Clear); g.fill(fuera); g.setComposite(AlphaComposite.SrcOver);
          g.setColor(BORDE); g.setStroke(new BasicStroke(2.5f)); g.draw(new java.awt.geom.RoundRectangle2D.Double(1.25,1.25,wi-2.5,he-2.5,RADIO-2,RADIO-2));
        } else { g.setColor(BORDE); g.setStroke(new BasicStroke(2f)); g.drawRect(1,1,wi-2,he-2); }
        g.dispose(); } };
    rp.getLayeredPane().add(marco, Integer.valueOf(JLayeredPane.DRAG_LAYER + 10));
    Runnable ajustar=()->{ marco.setBounds(0,0,rp.getLayeredPane().getWidth(),rp.getLayeredPane().getHeight()); };
    rp.getLayeredPane().addComponentListener(new ComponentAdapter(){ public void componentResized(ComponentEvent e){ ajustar.run(); } });
    ajustar.run();
    // La barra nueva es algo más alta que la de antes: si lo de dentro no cabe, la ventana crece (con un poco de aire abajo)
    SwingUtilities.invokeLater(()->{
      if(w instanceof Frame f && (f.getExtendedState()&Frame.MAXIMIZED_BOTH)!=0) return;
      Dimension pref=w.getPreferredSize();
      Rectangle pant=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
      int nh=Math.min(pant.height, Math.max(w.getHeight(), pref.height+12)), nw=Math.min(pant.width, Math.max(w.getWidth(), pref.width));
      if(nh!=w.getHeight()||nw!=w.getWidth()){ w.setSize(nw,nh); if(w.getY()+nh>pant.y+pant.height) w.setLocation(w.getX(), Math.max(pant.y, pant.y+pant.height-nh)); w.validate(); }
    });
    tp.setPreferredSize(new Dimension(tp.getWidth(),34)); tp.revalidate(); rp.revalidate(); tp.repaint();
  }
  static String titulo(Window w){ return w instanceof Frame f? f.getTitle() : w instanceof Dialog d? d.getTitle() : ""; }
}
